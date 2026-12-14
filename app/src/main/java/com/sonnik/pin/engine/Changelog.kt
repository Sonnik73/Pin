package com.sonnik.pin.engine

/** Раздел журнала изменений: «## 0.13» и пункты «- …». */
data class ChangelogEntry(val version: String, val items: List<String>)

object Changelog {
    fun parse(text: String): List<ChangelogEntry> {
        val entries = ArrayList<ChangelogEntry>()
        var version: String? = null
        val items = ArrayList<String>()
        // Последний пункт собирается по строкам в один буфер: дописывать к готовой строке — каждый раз переписывать её целиком,
        // на длинном пункте это росло квадратично.
        val last = StringBuilder()
        var open = false
        fun closeItem() {
            if (open) {
                items += last.toString()
                last.setLength(0)
                open = false
            }
        }
        fun flush() {
            closeItem()
            version?.let { entries += ChangelogEntry(it, items.toList()) }
            items.clear()
        }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("## ") -> {
                    flush()
                    version = line.removePrefix("## ").trim().removePrefix("v").removePrefix("V").trim()
                }
                // Вложенный пункт («  - …» с отступом) — строкой под предыдущим, а не пунктом того же уровня.
                (raw.startsWith(" ") || raw.startsWith("\t")) && line.startsWith("- ") && version != null && open ->
                    last.append("\n    ").append(line)
                (line.startsWith("- ") || line.startsWith("* ")) && version != null -> {
                    closeItem()
                    last.append(line.removePrefix("- ").removePrefix("* ").trim())
                    open = true
                }
                // Продолжение пункта на следующей строке.
                line.isNotEmpty() && !line.startsWith("#") && version != null && open ->
                    last.append(' ').append(line)
            }
        }
        flush()
        return entries
    }
}
