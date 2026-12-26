package com.sonnik.pin.engine

/** Одна строка CSV: номер физической строки файла, на которой она началась, и поля. */
internal class CsvRow(val line: Int, val cells: List<String>)

internal class CsvData(val list: List<CsvRow>, val cut: Boolean, val unclosed: Boolean) {
    /** Что не так с файлом целиком (уже на языке интерфейса); null — прочитан весь. */
    fun problem(): String? = when {
        unclosed -> tr("В файле не закрыта кавычка — последняя строка не прочитана")
        cut -> tr("В файле больше {0} строк — прочитано начало", PlannersImport.MAX_ROWS)
        else -> null
    }
}

/**
 * CSV (RFC 4180, терпимо): поле в кавычках может содержать разделители, кавычки («""») и переносы строк; кавычка в середине
 * поля без кавычек — просто знак; строка длиннее [PlannersImport.MAX_ROWS]-й и поле длиннее [PlannersImport.MAX_FIELD_CHARS]
 * не читаются. Некрытая кавычка до конца файла не глотает файл: отбрасывается только эта последняя строка.
 */
internal object Csv {
    /** Разделитель первой строки (заголовка): больше запятых, точек с запятой или табуляций — не в кавычках. */
    fun delimiter(line: String): Char {
        var quoted = false
        var comma = 0
        var semi = 0
        var tab = 0
        for (c in line) when (c) {
            '"' -> quoted = !quoted
            ',' -> if (!quoted) comma++
            ';' -> if (!quoted) semi++
            '\t' -> if (!quoted) tab++
        }
        return when {
            semi > comma && semi >= tab -> ';'
            tab > comma -> '\t'
            else -> ','
        }
    }

    fun parse(text: String, delimiter: Char): CsvData {
        val rows = ArrayList<CsvRow>()
        var cells = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var fresh = true
        var overflow = false
        var line = 1
        var rowLine = 1
        var cut = false

        fun endField() {
            if (cells.size < PlannersImport.MAX_COLUMNS) cells += field.toString() else overflow = true
            field.setLength(0)
            fresh = true
            overflow = false
        }

        fun endRow() {
            endField()
            // Строка из одних разделителей (пустые строки-пропуски в выгрузке Todoist) — не строка.
            if (cells.size > 1 || cells[0].isNotEmpty()) rows += CsvRow(rowLine, cells)
            cells = ArrayList()
            // Следующая строка начнётся на строке после этой; своя у каждой уже стоит с прошлой итерации.
            rowLine = line + 1
        }

        val n = text.length
        var i = if (text.startsWith("\uFEFF")) 1 else 0
        while (i < n) {
            if (rows.size >= PlannersImport.MAX_ROWS) {
                cut = true
                break
            }
            val c = text[i]
            when {
                quoted -> when {
                    c == '"' && i + 1 < n && text[i + 1] == '"' -> {
                        if (!overflow) field.append(c)
                        i += 2
                        continue
                    }
                    c == '"' -> quoted = false
                    // Перевод строки в кавычках — часть поля: строка файла считается, CRLF и одинокий CR приводятся к LF.
                    c == '\r' || c == '\n' -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        if (!overflow) field.append('\n')
                        line++
                    }
                    else -> if (!overflow) field.append(c)
                }
                // Кавычка в начале поля (пробелы перед ней не считаются) открывает поле в кавычках.
                c == '"' && fresh -> {
                    field.setLength(0)
                    quoted = true
                    fresh = false
                }
                c == delimiter -> endField()
                c == '\n' -> {
                    endRow()
                    line++
                }
                c == '\r' -> {
                    if (i + 1 < n && text[i + 1] == '\n') i++
                    endRow()
                    line++
                }
                else -> {
                    if (!overflow) field.append(c)
                    if (c != ' ' && c != '\t') fresh = false
                }
            }
            if (field.length >= PlannersImport.MAX_FIELD_CHARS) overflow = true
            i++
        }
        if (quoted) return CsvData(rows, cut, unclosed = true)
        if (field.isNotEmpty() || cells.isNotEmpty()) endRow()
        return CsvData(rows, cut, unclosed = false)
    }
}
