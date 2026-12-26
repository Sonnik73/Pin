package com.sonnik.pin.desktop

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.sonnik.pin.data.*
import com.sonnik.pin.ui.*
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class NotesPaneTest {
    private val now = 1760000000000L
    private val draft = NoteDraft("Мастерская", "## План на выходные\n- [ ] Выбрать краску\n- [x] Снять размеры\n![[Смета]]", "дом", "Дом/Ремонт")
    private val empty = PinData(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())

    @Test fun commitAndCheckFromWindows() {
        val data = Edits.saveNote(empty, NoteEdit("n", null, draft), now)
        val start = draft.body.indexOf("краску")
        val created = Edits.saveNote(data, Notebook.task("n", draft, start, start, TaskDraft("Краска", day = 20000), "t"), now + 1000)
        val done = Edits.setDone(created, "t", true, 20000, now + 2000)
        assertTrue(done.byId.getValue("n").body.contains("- [x] [[tasks/t|Краска]]"))
        val undone = Edits.setDone(done, "t", false, 20000, now + 3000)
        assertEquals(created.byId.getValue("n").body, undone.byId.getValue("n").body)
    }

    @Test fun editorAndGraphAtThreeWidths() {
        val first = Edits.saveNote(empty, NoteEdit("n", null, draft), now)
        val data = Edits.saveNote(first, NoteEdit("s", null, NoteDraft("Смета", "| Материал | Цена |\n| --- | --- |\n| Краска | 700 |\n![[Мастерская]]")), now)
        val docs = Documents(data.entries, data.people, data.lists)
        for (width in listOf(360, 800, 1160)) for (screen in listOf("preview", "graph", "write", "list")) {
            val nav = NoteNavigation {}
            if (screen == "preview") nav.show("n") else if (screen == "write") nav.show(draft = NoteDraft("Мастерская"))
            val scene = ImageComposeScene(width, 720, Density(1f)) {
                PinTheme(dark = width != 800) {
                    CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides DocumentAccess(docs) {}) {
                        Surface {
                            if (screen == "graph") NoteGraph(docs, "", {}, {})
                            else NotesPane(data.entries, emptyList(), emptyList(), 20000, width != 360, {}, { _, _ -> }, files = {})
                        }
                    }
                }
            }
            try {
                repeat(4) { scene.render(it * 300_000_000L).close() }
                val bytes = scene.render(1500_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                assertTrue(bytes.size > 2000)
                if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                    val out = File("build/screenshots/notes-" + width + "-" + screen + ".png")
                    out.parentFile.mkdirs()
                    out.writeBytes(bytes)
                }
            } finally { scene.close() }
        }
    }
}
