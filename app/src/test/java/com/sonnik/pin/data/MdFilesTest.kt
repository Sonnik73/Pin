package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MdDoc
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

    /** Прямой круговой разбор файлов людей, списков и записи с неизвестным типом: что не понял — не потерял. */
class MdFilesTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val now = LocalDateTime.of(2026, 11, 2, 12, 0).atZone(zone).toInstant().toEpochMilli()

    /** Как пишет Pin: чужие поля — в конце шапки, как у записи. */
    private val personText = "---\nid: p1\ntype: person\nname: Аня\nrelation: wife\n" +
        "created: 2026-11-01T18:05:00Z\nupdated: 2026-11-05T05:12:44Z\nник: anya\nгород: Казань\n---\nлюбит кофе\n"

    @Test
    fun `неизвестные поля человека читаются в extra и пишутся обратно`() {
        // В правленном руками файле чужие поля стояли где попало — Pin пишет их в конце шапки.
        val hand = personText.replace("ник: anya\nгород: Казань\n", "").replace("relation: wife\n", "relation: wife\nник: anya\nгород: Казань\n")
        val person = MdFiles.docToPerson(MdDoc.parse(hand), null, zone, now)!!
        assertEquals("Аня", person.name)
        assertEquals("WIFE", person.relation)
        assertEquals(mapOf("ник" to "anya", "город" to "Казань"), MdFiles.decodeExtra(person.extra))
        val back = MdFiles.personToDoc(person, zone).render()
        assertEquals(personText, back)
        // То же из записанного файла — и рядом с уже известным человеком.
        assertEquals(person, MdFiles.docToPerson(MdDoc.parse(back), null, zone, now + 1))
        assertEquals(person, MdFiles.docToPerson(MdDoc.parse(back), person, zone, now + 1))
        // Без чужих полей extra пусто, файл тот же, что прежде.
        val plain = person.copy(extra = null)
        assertNull(MdFiles.docToPerson(MdDoc.parse(MdFiles.personToDoc(plain, zone).render()), null, zone, now)!!.extra)
        assertEquals(personText.replace("ник: anya\nгород: Казань\n", ""), MdFiles.personToDoc(plain, zone).render())
    }

    /** Как пишет Pin. */
    private val listText = "---\nid: l1\ntype: list\nname: Дом\ncolor: green\norder: 3\n" +
        "created: 2026-11-01T18:05:00Z\nupdated: 2026-11-05T05:12:44Z\nicon: house\n---\n"

    @Test
    fun `неизвестные поля списка читаются в extra и пишутся обратно`() {
        val hand = listText.replace("icon: house\n", "").replace("order: 3\n", "order: 3\nicon: house\n")
        val list = MdFiles.docToList(MdDoc.parse(hand), null, zone, now)!!
        assertEquals("GREEN", list.color)
        assertEquals(3, list.sortOrder)
        assertEquals(mapOf("icon" to "house"), MdFiles.decodeExtra(list.extra))
        val back = MdFiles.listToDoc(list, zone).render()
        assertEquals(listText, back)
        assertEquals(list, MdFiles.docToList(MdDoc.parse(back), null, zone, now + 1))
        assertEquals(list, MdFiles.docToList(MdDoc.parse(back), list, zone, now + 1))
    }

    @Test
    fun `неизвестный тип записи ведёт себя как выведенный и пишется в файл тем, каким был`() {
        val head = "---\nid: e1\ntype: recipe\ntitle: Борщ\ncreated: 2026-11-01T18:05:00Z\nupdated: 2026-11-05T05:12:44Z\n---\nСварить.\n"
        // Без даты — план, как заметка руками; папка файла — планов.
        val plan = MdFiles.docToEntry(MdDoc.parse(head), null, emptyList(), zone, now)!!
        assertEquals(EntryType.PLAN, plan.entryType)
        assertEquals(mapOf(MdFiles.UNKNOWN_TYPE to "recipe"), MdFiles.decodeExtra(plan.extra))
        assertEquals("plans", MdFiles.folderOf(plan.entryType))
        val out = MdFiles.entryToDoc(plan, emptyMap(), zone).render()
        assertTrue(out, out.contains("type: recipe\n"))
        assertFalse(out, out.contains(MdFiles.UNKNOWN_TYPE))
        assertEquals(plan, MdFiles.docToEntry(MdDoc.parse(out), null, emptyList(), zone, now))
        // С датой — одноразовая задача.
        val task = MdFiles.docToEntry(MdDoc.parse(head.replace("type: recipe\n", "type: recipe\ndue: 2026-11-05\n")), null, emptyList(), zone, now)!!
        assertEquals(EntryType.ONE_TIME, task.entryType)
        assertTrue(MdFiles.entryToDoc(task, emptyMap(), zone).render().contains("type: recipe\n"))
        assertEquals("tasks", MdFiles.folderOf(task.entryType))
        // Известный тип в файле — прежний неизвестный снимается; у известных типов extra по-прежнему пусто.
        val known = MdFiles.docToEntry(MdDoc.parse(head.replace("type: recipe", "type: plan")), plan, emptyList(), zone, now)!!
        assertNull(known.extra)
        assertNull(MdFiles.docToEntry(MdDoc.parse(head.replace("type: recipe", "type: plan")), null, emptyList(), zone, now)!!.extra)
    }
}
