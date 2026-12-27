package com.sonnik.pin.data

import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Search
import com.sonnik.pin.ui.findSpouses
import com.sonnik.pin.ui.socialUrl
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class PersonContactsTest {
    private fun person(id: String, name: String) = PersonEntity(id, name, Relation.FRIEND.name, createdAt = 1000, updatedAt = 1000)
    private val a = person("a", "Иван")
    private val b = person("b", "Алёна").copy(note = "Кофе", phone = "01234")
    private val c = person("c", "Андрей")
    private val d = person("d", "Галина")
    private val phone = "+7 (901) 123-45-67"
    private val links = "https://example.org/a,b?x=3&y=4\nhttps://t.me/username"

    private fun save(people: List<PersonEntity>, id: String, draft: ContactDraft, now: Long = 2000): List<PersonEntity> {
        val p = people.single { it.id == id }
        val change = RecordEdits.savePerson(
            RecordEdits.PeopleBook(people, emptyList()), id, p.name, p.relation, p.note,
            null, emptyList(), 20000, now, { "new" }, contacts = draft,
        ).first
        return (people.associateBy { it.id } + change.people).values.toList()
    }

    private fun List<PersonEntity>.at(id: String) = single { it.id == id }

    @Test fun genderIsOptionalAndIndependentOfSpouseAndCategory() {
        val people = save(listOf(a, b), "a", ContactDraft(spouseId = "b", gender = "male"))
        val ivan = people.at("a")
        assertNull(people.at("b").gender)
        val draft = ContactDraft.of(ivan, people)
        assertEquals("male", draft.gender)
        assertEquals(a.relation, ivan.relation)
        val exported = MdFiles.personToDoc(ivan, ZoneOffset.UTC)
        assertEquals("male", exported.string("gender"))
        assertEquals("male", MdFiles.docToPerson(exported, null, ZoneOffset.UTC, 3000)?.gender)
        val partial = MdDoc(linkedMapOf("name" to "Иван И."), "")
        assertEquals("male", MdFiles.docToPerson(partial, ivan, ZoneOffset.UTC, 3000)?.gender)
        val cleared = save(people, "a", draft.copy(gender = null), 4000).at("a")
        assertNull(cleared.gender)
        assertEquals("b", cleared.spouseId)
        val full = MdFiles.personToDoc(cleared, ZoneOffset.UTC)
        assertFalse("gender" in full.fields)
        assertNull(MdFiles.docToPerson(full, ivan, ZoneOffset.UTC, 5000)?.gender)
        val merged = RecordMerge.person(a.copy(gender = "female"), a.copy(gender = "male"))
        val conflict = RecordMerge.conflicts(listOf(merged), emptyList()).single()
        assertEquals(setOf("male", "female"), conflict.options.map { it.gender }.toSet())
        for ((i, choice) in conflict.options.withIndex()) {
            val result = RecordMerge.resolve(conflict, i, 6000, merged, null)!!
            assertEquals(choice.gender, result.people.getValue("a").gender)
        }
    }

    @Test fun spouseSearchMatchesNamePartsAndFormattedPhoneWithoutLosingNamesakes() {
        val first = b.copy(name = "Алёна Смирнова", phone = phone)
        val twin = first.copy(id = "twin", phone = "555-11-22")
        val people = listOf(a, c.copy(name = "Тётя Алёна"), first, twin)
        assertEquals(people, findSpouses(people, "  "))
        assertEquals(listOf(first, twin), findSpouses(people, " СМИР   аЛеН "))
        assertEquals(listOf(first, twin, people[1]), findSpouses(people, "Алён"))
        assertEquals(listOf(first), findSpouses(people, "901123"))
        assertEquals(listOf(twin), findSpouses(people, "555 (11)"))
        assertTrue(findSpouses(people, "Несуществующее имя").isEmpty())
    }

    @Test fun changingOnlySpouseKeepsContactClockAndSharingOmitsNewFields() {
        val pair = save(listOf(a, b), "a", ContactDraft(spouseId = "b"))
        assertEquals(a.updatedAt, pair.at("a").updatedAt)
        val remote = a.copy(phone = phone, socialLinks = links, updatedAt = 1500)
        val merged = Spouses.merge(remote, pair.at("a"))
        assertEquals("b", merged.spouseId)
        assertEquals(phone, merged.phone)
        fun shared(p: PersonEntity) = RecordEdits.sharedPeople(
            RecordEdits.PeopleBook(listOf(p, pair.at("b")), emptyList()), listOf("a"),
        )
        assertEquals(shared(a), shared(merged.copy(gender = "male")))
    }

    @Test fun typedMatchIsMutualWithoutChangingCategoryOrOtherData() {
        val pair = save(listOf(a, b), "a", ContactDraft(" $phone ", "$links\nhttps://t.me/username", "  АЛЕНА "))
        assertEquals(2, pair.size)
        assertEquals("b", pair.at("a").spouseId)
        assertEquals(phone, pair.at("a").phone)
        assertEquals(links, pair.at("a").socialLinks)
        assertEquals(b.copy(spouseId = "a", spouseUpdatedAt = 2000), pair.at("b"))
        val renamed = pair.map { if (it.id == "b") it.copy(name = "Лена") else it }
        assertEquals("Лена", ContactDraft.of(pair.at("a"), renamed).spouseName)
        val fields = pair.at("a").contactSearchFields(renamed.associateBy { it.id })
        assertTrue(Search.matchesAll("Лена 901123", fields))
        assertTrue(Search.matchesAll("t.me/username", fields))
    }

    @Test fun newNameCreatesOneLinkedPersonAndNoExtraBirthday() {
        val people = save(listOf(a), "a", ContactDraft(spouseName = " Мария "))
        assertEquals(2, people.size)
        val maria = people.at("new")
        assertEquals("Мария", maria.name)
        assertEquals("a", maria.spouseId)
        assertEquals("new", people.at("a").spouseId)
        assertEquals(people, save(people, "a", ContactDraft.of(people.at("a"), people)))
        val detached = save(people, "new", ContactDraft())
        assertTrue(detached.all { it.spouseId == null && !it.deleted })
    }

    @Test fun ambiguousAndInvalidChoicesAreRejectedBeforeWriting() {
        val people = listOf(a, b, b.copy(id = "twin"), c.copy(deleted = true))
        for (invalid in listOf(
            ContactDraft(spouseName = "Алёна"), ContactDraft(spouseName = "Иван"),
            ContactDraft(spouseId = "a"), ContactDraft(spouseId = "c"), ContactDraft(spouseName = "[имя]"),
        )) {
            assertNotNull(invalid.match(people, "a", a.name).problem)
            assertTrue(runCatching { save(people, "a", invalid) }.exceptionOrNull() is IllegalArgumentException)
        }
        val pair = save(people, "a", ContactDraft(spouseName = "Алёна", spouseId = "twin"))
        assertEquals("twin", pair.at("a").spouseId)
        assertNull(pair.at("b").spouseId)
    }

    @Test fun changingAndDeletingPartnerDetachesBothFormerPartners() {
        val first = save(listOf(a, b, c, d), "a", ContactDraft(spouseId = "b"))
        val second = save(first, "c", ContactDraft(spouseId = "d"))
        val draft = ContactDraft(spouseId = "d")
        assertNotNull(draft.match(second, "a", a.name).problem)
        val result = save(second, "a", draft.copy(confirmedPreviousId = "c"))
        assertEquals("a", result.at("d").spouseId)
        assertEquals("d", result.at("a").spouseId)
        assertNull(result.at("b").spouseId)
        assertNull(result.at("c").spouseId)
        assertTrue(result.all { it.spouseUpdatedAt == 2001L })
        val deletion = RecordEdits.deletePerson(result.at("a"), emptyList(), 3000, result)
        assertTrue(deletion.people.getValue("a").deleted)
        assertFalse(deletion.people.getValue("d").deleted)
        assertTrue(deletion.people.values.all { it.spouseId == null })
    }

    @Test fun markdownRoundTripPreservesContactsAndUnknownKeysAndClearsEmptyFields() {
        val original = save(listOf(a, b), "a", ContactDraft(phone, links, spouseId = "b")).at("a")
            .copy(extra = MdFiles.encodeExtra(mapOf("custom" to "my data")))
        fun read(p: PersonEntity, base: PersonEntity?) = MdFiles.docToPerson(
            MdDoc.parse(MdFiles.personToDoc(p, ZoneOffset.UTC).render()), base, ZoneOffset.UTC, 3000,
        )
        assertEquals(original, read(original, null))
        assertEquals(a, read(a, original))
        val partial = MdFiles.docToPerson(MdDoc(linkedMapOf("name" to "Иван П."), "new note"), original, ZoneOffset.UTC, 3000)!!
        assertEquals(phone, partial.phone)
        assertEquals(links, partial.socialLinks)
        assertEquals("b", partial.spouseId)
        assertNull(read(b, null)!!.socialLinks)
        assertEquals("01234", read(b, null)!!.phone)
    }

    @Test fun independentPairChangeSurvivesNewerContactEditsAndStaleSnapshots() {
        val pair = save(listOf(a, b), "a", ContactDraft(spouseId = "b"))
        val newer = b.copy(updatedAt = 5000, phone = phone)
        val merged = Spouses.merge(newer, pair.at("b"))
        assertEquals(phone, merged.phone)
        assertEquals("a", merged.spouseId)
        val split = save(pair, "a", ContactDraft(), 4000)
        assertNull(Spouses.merge(merged, split.at("b")).spouseId)
        val other = save(listOf(a, b, c), "a", ContactDraft(spouseId = "c"), 3000)
        val conflict = listOf(other.at("a"), pair.at("b"), other.at("c"))
        val result = Spouses.reconcile(conflict)
        assertEquals("c", result.at("a").spouseId)
        assertEquals("a", result.at("c").spouseId)
        assertNull(result.at("b").spouseId)
        assertEquals(result, Spouses.reconcile(result))
        assertEquals(result, Spouses.reconcile(conflict.reversed()).reversed())
    }

    @Test fun onlyWebLinksAreOfferedToOpen() {
        assertEquals("https://t.me/username", socialUrl("t.me/username"))
        assertEquals("http://example.org/me", socialUrl("http://example.org/me"))
        assertNull(socialUrl("file:///C:/test"))
        assertNull(socialUrl("javascript:alert(1)"))
        assertNull(socialUrl("https://me:password@example.org"))
        assertNull(socialUrl("//example.org?redirect=https://example.com"))
        assertNull(socialUrl("not a url"))
    }
}
