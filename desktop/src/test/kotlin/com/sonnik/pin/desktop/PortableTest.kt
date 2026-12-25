package com.sonnik.pin.desktop

import com.sonnik.pin.engine.Attachments
import java.io.File
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PortableTest {
    @get:Rule val folder = TemporaryFolder()

    private fun profile(root: File) = PortableHome(root.resolve("Pin.exe")).also { it.prepare() }

    @Test
    fun settingsAndOfflineEditsFollowAMovedFolder() {
        val root = folder.newFolder("Диск A")
        val first = profile(root)
        val zip = first.data.resolve("Мои дела.zip")
        val settings = first.preferences("settings")
        settings.put("zip", first.storePath(zip.path))
        settings.putInt("ui_scale", 95)
        settings.putBoolean("tray_on_close", false)
        settings.flush()
        first.preferences("focus").apply { putInt("round", 3); flush() }
        val (tasks, id) = Edits.create(PinData.EMPTY, Draft("Call", day = 20000L), 1L)
        val bytes = byteArrayOf(9, 8, 7)
        val withFile = Edits.addAttachment(tasks, id, "notes.txt", bytes, 2L)
        LocalCopy(first.copies, first::storePath).save(zip.path, withFile, true, ZoneOffset.UTC)

        val target = folder.root.resolve("Новый диск")
        assertTrue(root.renameTo(target))
        val moved = profile(target)
        val prefs = moved.preferences("settings")
        val path = moved.openPath(prefs.get("zip", ""))!!
        assertEquals(moved.data.resolve(zip.name).path, path)
        assertEquals(95, prefs.getInt("ui_scale", 0))
        assertFalse(prefs.getBoolean("tray_on_close", true))
        assertEquals(3, moved.preferences("focus").getInt("round", 0))
        val copy = LocalCopy(moved.copies, moved::storePath).load(path, ZoneOffset.UTC)!!
        assertTrue(copy.unsaved)
        val task = copy.data.byId.getValue(id)
        assertEquals("Call", task.title)
        assertArrayEquals(bytes, copy.data.blob(Attachments.parse(task.attachments).single()))
        assertFalse(root.exists())
    }

    @Test
    fun separateProfilesAndExternalPaths() {
        val a = profile(folder.newFolder("Pin"))
        val b = profile(folder.newFolder("Pin-2"))
        val outside = b.data.resolve("Pin.zip").path
        assertEquals(outside, a.storePath(outside))
        assertEquals(outside, a.openPath(outside))
        assertEquals("./data/Pin.zip", b.storePath(outside))
        assertNull(a.openPath("./../Pin-2/data/Pin.zip"))
        assertNull(a.openPath("Pin.zip"))
        a.preferences("secrets").apply { putBoolean("shared-file-encrypt", true); flush() }
        assertFalse(b.preferences("secrets").getBoolean("shared-file-encrypt", false))
        a.preferences("focus").apply { putInt("round", 2); flush(); clear(); flush() }
        assertEquals(0, profile(a.data.parentFile).preferences("focus").keys().size)
        assertFalse(a.data.resolve("settings.properties").exists())
        assertFalse(a.data.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }

    @Test
    fun unusableDataFolderStopsStartup() {
        val root = folder.newFolder("blocked")
        root.resolve("data").writeText("keep")
        assertThrows(java.io.IOException::class.java) { profile(root) }
        assertEquals("keep", root.resolve("data").readText())
    }

    @Test
    fun zipUpdateRequiresPublishedAssetFromThisRelease() {
        val url = "https://github.com/Sonnik73/Pin/releases/download/v1.37/Pin-1.37-Portable.zip"
        fun asset(link: String, state: String = "uploaded") = Json.parseToJsonElement(
            """{"name":"Pin-1.37-Portable.zip","browser_download_url":"$link","size":12345,"state":"$state"}""",
        ).jsonObject
        val link = portableAsset("v1.37", listOf(asset(url)))!!
        assertEquals(url, link.url)
        assertEquals(12345L, link.bytes)
        assertNull(link.ofRelease("v1.38"))
        assertNull(portableAsset("v1.36", listOf(asset(url))))
        assertNull(portableAsset("v1.37", listOf(asset(url, "starter"))))
        assertNull(portableAsset("v1.37", listOf(asset(url.replace("github.com", "example.org")))))
        assertNull(portableAsset("v1.37", listOf(asset(url.replace("-Portable.zip", ".msi")))))
        assertTrue(updateBannerText(UpdateBannerState("1.37", installed = false, portable = true)).contains("Portable"))
    }
}
