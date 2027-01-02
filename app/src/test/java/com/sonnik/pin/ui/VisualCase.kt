package com.sonnik.pin.ui

import com.sonnik.pin.data.Documents
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.PinStyle
import java.io.File

/** Одинаковый порядок строк для проверки касанием и колесом мыши. */
internal fun personHistorySample(count: Int, lastClosed: Boolean = false): Documents {
    val person = PersonEntity("p", "Ира", "OTHER", createdAt = 1, updatedAt = 1)
    val entries = (1..count).map {
        EntryEntity("e$it", "ONE_TIME", "Акт $it", "Станок $it — [[Ира]]",
            status = if (lastClosed && it == count) "DONE" else "OPEN", createdAt = 1, updatedAt = 1)
    }
    return Documents(entries, listOf(person), emptyList())
}

/** Одни и те же сценарии на обеих платформах. Размер не масштабируем вместе с содержимым. */
internal data class VisualCase(
    val width: Int, val height: Int, val scale: Int, val lang: Lang,
    val style: PinStyle, val palette: ThemePalette, val dark: Boolean, val count: Int,
) {
    val name = "${width}x$height-$scale-$lang-$style-$palette-${if (dark) "dark" else "light"}-$count"
    val output get() = File("build/visual/$name.png").apply { parentFile?.mkdirs() }

    fun tasks(today: Long) = List(count) { i ->
        val title = if (lang == Lang.RU) "Подготовить отчёт о встрече" else "Prepare the meeting report"
        EntryEntity(id = "task$i", type = EntryType.ONE_TIME.name, dueDay = today, originalDay = today,
            title = (if (i == 0) "$title ".repeat(8) else "$title ") + i, createdAt = 1L + i, updatedAt = 1L + i)
    }

    companion object {
        fun matrix(phone: Boolean): List<VisualCase> = buildList {
            val sizes = if (phone) listOf(320 to 480, 360 to 800, 480 to 900)
                        else listOf(320 to 480, 1366 to 768, 1920 to 1080)
            val colors = ThemePalette.entries - ThemePalette.DYNAMIC
            for ((i, size) in sizes.withIndex()) for ((j, scale) in listOf(90, 100, 110).withIndex()) {
                for (lang in listOf(Lang.RU, Lang.EN)) {
                    val n = this.size
                    add(VisualCase(size.first, size.second, scale, lang, PinStyle.entries[(n + i) % PinStyle.entries.size],
                        colors[n % colors.size], (n + j + i) % 2 == 1, listOf(0, 1, 40)[(i + j) % 3]))
                }
            }
        }
    }
}
