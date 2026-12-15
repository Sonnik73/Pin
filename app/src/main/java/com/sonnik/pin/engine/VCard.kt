package com.sonnik.pin.engine

/** Человек для обмена: имя, кто это, заметка и день рождения (год — по желанию). */
data class SharedPerson(
    val name: String,
    val relation: String = "",
    val note: String = "",
    val month: Int? = null,
    val day: Int? = null,
    val year: Int? = null,
    val remindDays: List<Int> = emptyList(),
) {
    val hasBirthday: Boolean get() = month != null && day != null
}

/**
 * Обмен людьми через vCard (.vcf): такой файл понимают Pin, «Контакты» и почти любые приложения.
 * Пишем vCard 3.0 с BDAY и своими полями X-PIN-*; читаем терпимо: свёрнутые строки, разные форматы BDAY,
 * файлы из Google Контактов и телефонных книг.
 */
object VCard {
    fun write(people: List<SharedPerson>): String = buildString {
        for (p in people) {
            property("BEGIN:VCARD")
            property("VERSION:3.0")
            property("FN:" + escape(p.name))
            // Имя — в компонент имени, а не фамилии (N:Фамилия;Имя;…): у Pin одно имя на всё, и «Аня» — не фамилия.
            property("N:;" + escape(p.name) + ";;;")
            if (p.hasBirthday) {
                // Цифры — всегда обычные: `format` без локали в арабской даёт другие, и дату не прочитает никто.
                val md = "%02d-%02d".format(java.util.Locale.ROOT, p.month, p.day)
                property("BDAY:" + if (p.year != null) "%04d-%s".format(java.util.Locale.ROOT, p.year, md) else "--$md")
            }
            if (p.note.isNotBlank()) property("NOTE:" + escape(p.note))
            if (p.relation.isNotBlank()) property("X-PIN-RELATION:" + escape(p.relation))
            if (p.remindDays.isNotEmpty()) property("X-PIN-REMIND:" + p.remindDays.joinToString(","))
            property("END:VCARD")
        }
    }

    /** Строка свойства, свёрнутая по 75 октетов (RFC 2426, 2.6): продолжение — с пробела, знак не разрезается. */
    private fun StringBuilder.property(line: String) {
        var used = 0
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val width = when (cp) {
                in 0x0000..0x007F -> 1
                in 0x0080..0x07FF -> 2
                in 0x0800..0xFFFF -> 3
                else -> 4
            }
            if (used + width > 75) {
                append("\r\n ")
                used = 1
            }
            appendCodePoint(cp)
            used += width
            i += Character.charCount(cp)
        }
        append("\r\n")
    }

    fun parse(text: String): List<SharedPerson> {
        // Развернуть свёрнутые строки (продолжение начинается с пробела или таба), а в QUOTED-PRINTABLE — мягкие переносы:
        // строка, кончающаяся «=», склеивается со следующей. Только у такого свойства: у PHOTO в base64 «=» в конце — знак
        // заполнения, и убирать его нельзя.
        val lines = ArrayList<String>()
        for (raw in text.replace("\r\n", "\n").replace('\r', '\n').lines()) {
            val prev = lines.lastOrNull()
            when {
                prev != null && prev.endsWith("=") && prev.substringBefore(':').contains("QUOTED-PRINTABLE", ignoreCase = true) ->
                    lines[lines.lastIndex] = prev.dropLast(1) + raw.trimStart()
                prev != null && (raw.startsWith(" ") || raw.startsWith("\t")) -> lines[lines.lastIndex] = prev + raw.substring(1)
                else -> lines += raw
            }
        }
        val result = ArrayList<SharedPerson>()
        var fields: MutableMap<String, String>? = null
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.equals("BEGIN:VCARD", ignoreCase = true) -> fields = HashMap()
                line.equals("END:VCARD", ignoreCase = true) -> {
                    fields?.let { toPerson(it) }?.let(result::add)
                    fields = null
                }
                fields != null -> {
                    val colon = line.indexOf(':').takeIf { it > 0 } ?: continue
                    val head = line.substring(0, colon)
                    // «item1.BDAY;VALUE=date» → BDAY; пробел перед двоеточием («FN :Аня») имени не портит.
                    val key = head.trim().substringBefore(';').substringAfterLast('.').trim().uppercase()
                    fields.putIfAbsent(key, decodeValue(head, line.substring(colon + 1)))
                }
            }
        }
        return result
    }

    private val QUOTED = Regex("""=([0-9A-Fa-f]{2})""")
    private val CHARSET = Regex("""CHARSET=([^;]+)""")

    /**
     * Значение свойства. vCard 2.1 (старые телефоны, Outlook) пишет кириллицу в QUOTED-PRINTABLE: «=D0=90=D0=BD=D1=8F» —
     * иначе человек получал имя из таких строк. Байты раскрываются по CHARSET, а если он не назван — как UTF-8 с откатом в cp1251.
     */
    private fun decodeValue(head: String, value: String): String {
        val params = head.substringAfter(';', "").uppercase()
        if (!params.contains("QUOTED-PRINTABLE")) return value
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < value.length) {
            val m = if (value[i] == '=') QUOTED.matchAt(value, i) else null
            if (m != null) {
                bytes.write(m.groupValues[1].toInt(16))
                i += 3
            } else {
                bytes.write(value.substring(i, i + Character.charCount(value.codePointAt(i))).toByteArray(Charsets.UTF_8))
                i += Character.charCount(value.codePointAt(i))
            }
        }
        val charset = CHARSET.find(params)?.groupValues?.get(1)?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() }
        val utf8 = bytes.toByteArray().toString(charset ?: Charsets.UTF_8)
        return if (charset == null && '\uFFFD' in utf8) bytes.toByteArray().toString(java.nio.charset.Charset.forName("windows-1251")) else utf8
    }

    /** Компоненты N разделены «;», а «\;» внутри фамилии — знак, а не разделитель. */
    private val N_PARTS = Regex("""(?<!\\);""")

    private fun toPerson(f: Map<String, String>): SharedPerson? {
        val name = f["FN"]?.let(::unescape)?.trim()?.takeIf { it.isNotEmpty() }
            ?: f["N"]?.split(N_PARTS)?.let { parts -> listOf(parts.getOrNull(1), parts.getOrNull(0)) }
                ?.mapNotNull { it?.let(::unescape)?.trim()?.takeIf(String::isNotEmpty) }?.joinToString(" ")?.takeIf { it.isNotEmpty() }
            ?: return null
        val bday = f["BDAY"]?.let(::parseBirthday)
        return SharedPerson(
            name = RuText.nfc(name),
            relation = RuText.nfc(f["X-PIN-RELATION"]?.let(::unescape).orEmpty()),
            note = RuText.nfc(f["NOTE"]?.let(::unescape).orEmpty()),
            month = bday?.first,
            day = bday?.second,
            year = bday?.third,
            remindDays = f["X-PIN-REMIND"]?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.filter { it in 0..60 }.orEmpty(),
        )
    }

    /** «1997-11-10», «19971110», «--11-10», «--1110», «1997-11-10T00:00:00Z» → (месяц, день, год?). */
    fun parseBirthday(value: String): Triple<Int, Int, Int?>? {
        val v = value.trim().substringBefore('T')
        val noYear = v.startsWith("--")
        val digits = v.removePrefix("--").filter(Char::isDigit)
        val (year, rest) = when {
            noYear && digits.length == 4 -> null to digits
            !noYear && digits.length == 8 -> digits.take(4).toInt() to digits.drop(4)
            else -> return null
        }
        val month = rest.take(2).toInt()
        val day = rest.drop(2).toInt()
        if (month !in 1..12 || runCatching { java.time.MonthDay.of(month, day) }.isFailure) return null
        // 1604 — так Apple помечает «год не указан», 1601 — так Outlook: дата остаётся, без возраста.
        // Прежде такая заглушка браковала весь день рождения.
        val real = year?.takeIf { it > 1800 }?.takeIf { RuText.yearAllowed(it) }
        return Triple(month, day, real)
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    private fun unescape(s: String) = s.replace(Regex("""\\([nN,;\\])""")) { m ->
        when (val c = m.groupValues[1]) {
            "n", "N" -> "\n"
            else -> c
        }
    }
}

/** Что сделает импорт с человеком из файла. */
enum class ImportAction {
    ADD, ADD_BIRTHDAY, SKIP;

    /** Название на экране — на языке интерфейса; геттер, потому что язык меняется при работающем приложении. */
    val title: String
        get() = when (this) {
            ADD -> tr("новый")
            ADD_BIRTHDAY -> tr("добавится день рождения")
            SKIP -> tr("уже есть")
        }
}

object PeopleImport {
    /**
     * План импорта: по имени (без регистра, ё = е). Нового — добавить; если человек есть без дня рождения,
     * а в файле он есть — дописать дату; иначе пропустить (свои данные не перезаписываем).
     */
    fun plan(existing: Map<String, Boolean>, incoming: List<SharedPerson>): List<Pair<SharedPerson, ImportAction>> {
        val known = existing.mapKeys { Search.normalize(it.key) }
        // Из нескольких записей с одним именем берётся та, где есть день рождения (иначе первая): прежде побеждала первая,
        // даже без даты, — и день рождения со второй терялся.
        val best = HashMap<String, Int>()
        incoming.forEachIndexed { i, p -> best.putIfAbsent(Search.normalize(p.name), i) }
        incoming.forEachIndexed { i, p ->
            val key = Search.normalize(p.name)
            if (p.hasBirthday && !incoming[best.getValue(key)].hasBirthday) best[key] = i
        }
        return incoming.mapIndexed { i, p ->
            val key = Search.normalize(p.name)
            val action = when {
                best.getValue(key) != i -> ImportAction.SKIP
                key !in known -> ImportAction.ADD
                known[key] == false && p.hasBirthday -> ImportAction.ADD_BIRTHDAY
                else -> ImportAction.SKIP
            }
            p to action
        }
    }
}
