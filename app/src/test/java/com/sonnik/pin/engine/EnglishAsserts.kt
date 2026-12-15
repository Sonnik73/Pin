package com.sonnik.pin.engine

import org.junit.Assert.assertFalse

/** В английском тексте нет кириллицы — иначе на английском интерфейсе осталось русское слово. */
internal fun assertEnglish(text: String) {
    assertFalse("кириллица в английском тексте: «$text»", text.any { it in '\u0400'..'\u04FF' })
}

/** То же для каждого текста списка. */
internal fun assertEnglish(texts: Collection<String>) = texts.forEach { assertEnglish(it) }
