package com.sonnik.pin.engine

import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.*
import org.junit.Test

class FeedbackTest {
    @Test fun allEmailDraftsUseTheSupportAddress() {
        for (kind in FeedbackKind.entries) {
            val draft = FeedbackDraft(kind, "Hello")
            for (includeBody in listOf(true, false)) {
                val link = draft.link(github = false, includeBody = includeBody)!!
                assertEquals("mailto:pin.support.app@gmail.com", link.substringBefore('?'))
            }
        }
    }

    @Test fun draftsDoNotIncludeDetailsByDefault() {
        val draft = FeedbackDraft(FeedbackKind.BUG, "  Ошибка  ", "  1. Открыть  ")
        assertEquals("Ошибка\n\n" + tr("Как повторить ошибку?") + "\n1. Открыть", draft.body)
        assertFalse(draft.body.contains("Android"))
        assertEquals(draft.body + "\n\nAndroid 15", draft.copy(details = "Android 15").body)
        assertEquals("Ошибка", draft.copy(kind = FeedbackKind.IDEA).body)
        assertNull(draft.copy(kind = FeedbackKind.MESSAGE).link(true))
        assertNull(draft.copy(text = "  ").link(false))
    }

    @Test fun linksPreserveUnicodeAndDoNotInjectParameters() {
        val raw = "Тест + 5% #1? &cc=x@x.org\n🍎 / &body=X"
        val draft = FeedbackDraft(FeedbackKind.IDEA, raw)
        for (github in listOf(true, false)) {
            val url = draft.link(github)!!
            assertEquals(if (github) "https" else "mailto", URI(url).scheme)
            assertTrue(url.startsWith(if (github) "$PIN_REPOSITORY/issues/new?title=" else "mailto:$SUPPORT_EMAIL?subject="))
            assertEquals(1, url.count { it == '&' })
            assertFalse(url.contains('+'))
            assertEquals(if (github) raw else raw.replace("\n", "\r\n"),
                URLDecoder.decode(url.substringAfter("&body="), "UTF-8"))
        }
    }

    @Test fun longDraftKeepsFullTextForManualPaste() {
        val raw = "Пример".repeat(500)
        val draft = FeedbackDraft(FeedbackKind.BUG, raw)
        for (github in listOf(true, false)) {
            assertNull(draft.link(github))
            assertFalse(draft.link(github, includeBody = false)!!.contains("&body="))
        }
        assertEquals(raw, draft.body)
    }

    @Test fun previewMatchesWhatIsShared() {
        val details = FeedbackInfo("1.24 (128)", "Android 15", "Crystal", true, PinStyle.CLASSIC, 105).preview()
        for (part in listOf("Pin 1.24 (128)", "Android 15", "Crystal", tr("Тёмная"), tr("Классический"), "105%")) {
            assertTrue(details.contains(part))
        }
        val draft = FeedbackDraft(FeedbackKind.MESSAGE, "Hello", details = details)
        assertEquals("Hello\n\n$details", draft.body)
    }
}
