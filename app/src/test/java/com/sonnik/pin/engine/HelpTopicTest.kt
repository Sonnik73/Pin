package com.sonnik.pin.engine

import org.junit.Assert.*
import org.junit.Test

class HelpTopicTest {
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
