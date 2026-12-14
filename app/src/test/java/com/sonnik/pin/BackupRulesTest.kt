package com.sonnik.pin

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.File

/**
 * Облачная копия Android: база, настройки и журнал копируются, а скачанный APK обновления и вложения — нет (квота копии
 * 25 МБ, после восстановления APK не нужен). Правила — до Android 12 и с неё; при переносе на новый телефон вложения едут.
 * Правила читаются из собранных ресурсов, подключение — из манифеста (у [android.content.pm.ApplicationInfo] этих полей
 * в публичном SDK нет).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupRulesTest {
    private class Tag(val name: String, val attrs: Map<String, String>, val children: MutableList<Tag> = mutableListOf()) {
        fun find(n: String): Tag? = if (name == n) this else children.firstNotNullOfOrNull { it.find(n) }
        fun excludes(): List<Pair<String?, String?>> = children.filter { it.name == "exclude" }.map { it.attrs["domain"] to it.attrs["path"] }
    }

    private fun tree(id: Int): Tag {
        val xml = ApplicationProvider.getApplicationContext<Application>().resources.getXml(id)
        val stack = ArrayDeque<Tag>()
        var root: Tag? = null
        var event = xml.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val tag = Tag(xml.name, (0 until xml.attributeCount).associate { xml.getAttributeName(it) to xml.getAttributeValue(it) })
                root = root ?: tag
                stack.lastOrNull()?.children?.add(tag)
                stack.addLast(tag)
            } else if (event == XmlPullParser.END_TAG) {
                stack.removeLast()
            }
            event = xml.next()
        }
        xml.close()
        return requireNotNull(root)
    }

    @Test
    fun `манифест оставляет копирование включённым и подключает оба правила`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "app/src/main/AndroidManifest.xml").exists() }
        val application = File(root, "app/src/main/AndroidManifest.xml").readText().substringAfter("<application").substringBefore('>').replace(Regex("\\s+"), " ")
        assertTrue(application, Regex("""android:allowBackup="true"""").containsMatchIn(application))
        assertTrue(application, Regex("""android:fullBackupContent="@xml/backup_rules"""").containsMatchIn(application))
        assertTrue(application, Regex("""android:dataExtractionRules="@xml/data_extraction_rules"""").containsMatchIn(application))
    }

    @Test
    fun `до Android 12 в копию не попадают APK обновления и вложения`() {
        val full = tree(R.xml.backup_rules)
        assertEquals("full-backup-content", full.name)
        assertEquals(listOf("file" to "updates", "file" to "attachments"), full.excludes())
        // База, настройки и журнал в правила не входят — копируются как прежде.
        assertTrue(full.children.all { it.name == "exclude" })
    }

    @Test
    fun `с Android 12 в облако — то же, при переносе на телефон вложения едут`() {
        val rules = tree(R.xml.data_extraction_rules)
        assertEquals("data-extraction-rules", rules.name)
        assertEquals(listOf("file" to "updates", "file" to "attachments"), requireNotNull(rules.find("cloud-backup")).excludes())
        assertEquals(listOf("file" to "updates"), requireNotNull(rules.find("device-transfer")).excludes())
        assertNull("ничего, кроме исключений, не перечислено", rules.find("include"))
    }
}
