package com.sonnik.pin.engine

import org.junit.Assert.*
import org.junit.Test

class HelpTopicTest {
    @Test fun txtExampleAndChatPromptWorkInBothLanguages() {
        val old = Strings.lang
        try {
            for (lang in listOf(Lang.RU, Lang.EN)) {
                Strings.setLang(lang)
                val parsed = PeopleFile.parse(peopleTxtExample.toByteArray(), 2026)
                assertEquals(2, parsed.people.size)
                assertTrue(parsed.skipped.isEmpty())
                assertEquals(1997, parsed.people[0].year)
                assertEquals(11, parsed.people[0].month)
                assertEquals(10, parsed.people[0].day)
                assertNull(parsed.people[1].year)
                assertEquals(3, parsed.people[1].month)
                assertEquals(4, parsed.people[1].day)
                for (desktop in listOf(true, false)) {
                    assertTrue(HelpTopic.PEOPLE.steps(desktop).any { it.contains(peopleTxtExample) })
                }
                val prompt = com.sonnik.pin.data.ChatNotes.prompt
                assertEquals(lang == Lang.RU, Regex("[А-Яа-яЁё]").containsMatchIn(prompt))
                for (token in listOf("# ", "## ", "UTF-8", "Pin-Notes.zip", "Pin/notes/", "- [x]", "- [ ]")) {
                    assertTrue(token, prompt.contains(token))
                }
            }
        } finally { Strings.setLang(old) }
    }

    @Test fun allTopicsAreLocalized() {
        val old = Strings.lang
        try {
            for (lang in listOf(Lang.RU, Lang.EN, Lang.RU)) {
                Strings.setLang(lang)
                val russian = Regex("[А-Яа-яЁё]")
                assertEquals(HelpTopic.entries.size, HelpTopic.entries.map { it.title }.distinct().size)
                for (topic in HelpTopic.entries) for (desktop in listOf(false, true)) {
                    val steps = topic.steps(desktop)
                    assertTrue(topic.name, steps.size in 2..4)
                    for (line in steps + topic.title) {
                        assertTrue(topic.name, line.isNotBlank())
                        assertEquals(line, lang == Lang.RU, russian.containsMatchIn(line))
                    }
                }
            }
            assertTrue(HelpTopic.CALENDAR.steps(true).any { "Перетащите" in it })
            assertTrue(HelpTopic.CALENDAR.steps(false).none { "Перетащите" in it })
            assertTrue(HelpTopic.REMINDERS.steps(false).any { "Android" in it })
            assertTrue(HelpTopic.REMINDERS.steps(true).none { "Android" in it })
        } finally {
            Strings.setLang(old)
        }
    }
}
