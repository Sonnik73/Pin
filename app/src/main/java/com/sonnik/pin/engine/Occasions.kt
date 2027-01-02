package com.sonnik.pin.engine

import java.time.LocalDate

/**
 * Кто человек пользователю. Имена enum хранятся в базе и файлах; кроме них можно записать свою категорию
 * обычным текстом («крёстный», «тренер») — см. [key] и [title].
 */
enum class Relation(
    /** Русское название — данные, а не надпись: по нему [known] узнаёт категорию, записанную словом, при любом языке интерфейса. */
    val ruTitle: String,
) {
    WIFE("жена"),
    HUSBAND("муж"),
    FAMILY("родственник"),
    FRIEND("друг"),
    COLLEAGUE("коллега"),
    OTHER("знакомый");

    /** Название на экране — на языке интерфейса; геттер, потому что язык меняется при работающем приложении. */
    val title: String get() = tr(ruTitle)

    companion object {
        fun parse(value: String?): Relation = entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: OTHER

        /** Встроенная категория по имени enum или по русскому названию; null — своя. */
        fun known(value: String?): Relation? {
            val v = value?.trim() ?: return null
            return entries.firstOrNull { it.name.equals(v, ignoreCase = true) || it.ruTitle.equals(v, ignoreCase = true) }
        }

        /** Что хранить: имя enum для встроенных, текст — для своей категории (с маленькой буквы, без лишних пробелов). */
        fun key(value: String?): String {
            known(value)?.let { return it.name }
            val custom = value?.trim()?.replace(Regex("""\s+"""), " ").orEmpty()
            return if (custom.isEmpty()) OTHER.name else custom.lowercase()
        }

        /** Подпись для экрана: «жена», «муж»… или своя категория как есть. */
        fun title(value: String?): String = known(value)?.title ?: value?.trim()?.takeIf { it.isNotEmpty() } ?: OTHER.title

        /** Свои категории, уже встречающиеся у людей, — чтобы предложить их кнопками. */
        fun customOf(values: Collection<String?>): List<String> =
            values.filter { known(it) == null }.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct().sorted()
    }
}

/** Статус подарка: идея → куплен → подарен. */
enum class GiftStatus {
    IDEA, BOUGHT, GIVEN;

    fun next(): GiftStatus? = entries.getOrNull(ordinal + 1)

    /** Название на экране — на языке интерфейса; геттер, потому что язык меняется при работающем приложении. */
    val title: String
        get() = when (this) {
            IDEA -> tr("идея")
            BOUGHT -> tr("куплен")
            GIVEN -> tr("подарен")
        }

    companion object {
        fun parse(value: String?): GiftStatus = entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: IDEA
    }
}

/** Повод: день рождения или праздник, ближайший его день. */
data class Occasion(
    val entryId: String,
    val type: EntryType,
    val title: String,
    val day: Long,
    val personId: String? = null,
    /** Сколько исполнится в этот день (если известен год рождения). */
    val age: Int? = null,
)

/**
 * Подарок для расчёта напоминаний. [updatedAt] — момент последней правки записи (мс): повод у подарка один на все годы,
 * и по нему видно, этот подарок или остался с прошлого года. Обязательный: без него подаренная в прошлом году «Книга»
 * выключает напоминание на все следующие. Явный null — время неизвестно, считается подарком этого повода.
 */
data class GiftInfo(
    val id: String,
    val occasionId: String?,
    val personId: String?,
    val status: GiftStatus,
    val updatedAt: Long?,
)

/** Напоминание о поводе: «через 7 дней — день рождения Маши». */
data class OccasionNotice(val occasion: Occasion, val daysLeft: Long, val needGift: Boolean)

object Occasions {
    /** Сколько лет исполнится в день [day] человеку, родившемуся в [birthYear]. */
    /**
     * Ближайший день рождения от [today]: «29 ноября, через 28 дней · исполнится 51».
     * Сегодняшний день рождения — «сегодня!». Год не указан — без возраста.
     */
    fun nextBirthdayText(month: Int, day: Int, year: Int?, today: Long): String {
        val next = runCatching { RepeatRule.Yearly(month, day).nextAfter(today - 1, today) }.getOrNull() ?: return ""
        val left = next - today
        val whenText = when (left) {
            0L -> tr("сегодня!")
            1L -> tr("завтра")
            else -> tr("через {0} {1}", left, RuText.plural(left, "день", "дня", "дней"))
        }
        // Неразрывный пробел: при переносе «исполнится 51» не разрывается.
        val age = ageOn(year, next)?.let { tr(" · исполнится\u00A0{0}", it) } ?: ""
        return "${RuText.dayMonth(day, month)}, $whenText$age"
    }

    fun ageOn(birthYear: Int?, day: Long): Int? {
        val year = birthYear ?: return null
        val age = LocalDate.ofEpochDay(day).year - year
        return age.takeIf { it in 0..150 }
    }

    const val MAX_REMIND_DAYS = 60

    /** Для формы проверяем каждое число до разбора. */
    fun remindDaysProblem(text: String): String? {
        val invalid = text.split(',', ' ', ';').map(String::trim).any {
            it.isNotEmpty() && it.toIntOrNull()?.let { n -> n in 1..MAX_REMIND_DAYS } != true
        }
        return if (invalid) tr("Напомнить за — числа от 1 до 60 через запятую, например 7, 1") else null
    }

    /** При чтении прежних записей сохраняем все допустимые интервалы. */
    fun parseRemindDays(text: String?): List<Int> =
        text?.split(',', ' ', ';')?.mapNotNull { it.trim().toIntOrNull() }?.filter { it in 1..MAX_REMIND_DAYS }?.distinct()?.sortedDescending()
            ?: DEFAULT_REMIND_DAYS

    fun formatRemindDays(days: List<Int>): String = days.distinct().sortedDescending().joinToString(",")

    val DEFAULT_REMIND_DAYS = listOf(7, 1)

    /** За сколько дней до повода напоминать купить подарок. */
    const val GIFT_LEAD_DAYS = 7

    /**
     * Подарок относится к ближайшему поводу: поводы повторяются каждый год, и если от последней правки записи до повода
     * больше полугода, правка была к прошлогоднему. Подаренная в прошлом году «Книга» иначе выключала напоминание на все
     * следующие годы; купленный в прошлом году позже праздника и не помеченный подаренным — тоже.
     */
    const val GIFT_LOOKBACK_DAYS = 182

    private const val DAY_MS = 86_400_000L

    /**
     * Подарок куплен или подарен к [o], а не к прошедшему поводу. Купленный в январе к мартовскому дню рождения считается;
     * купленный к прошлому году даже в марте (праздновали позже) — нет: скорее напомнить лишний раз, чем молчать.
     */
    fun giftIsFor(gift: GiftInfo, o: Occasion): Boolean {
        val at = gift.updatedAt ?: return true
        return at >= (o.day - GIFT_LOOKBACK_DAYS) * DAY_MS
    }

    /**
     * Напоминания на сегодня: повод через ровно N дней из его списка напоминаний; праздники — за день.
     * Если до повода неделя или меньше, а купленного к нему подарка нет, но есть идеи или это день рождения — нужен подарок.
     */
    fun notices(
        occasions: List<Occasion>,
        remindDaysOf: (Occasion) -> List<Int>,
        gifts: List<GiftInfo>,
        today: Long,
    ): List<OccasionNotice> = occasions.mapNotNull { o ->
        val left = o.day - today
        if (left <= 0) return@mapNotNull null
        val forOccasion = gifts.filter { it.occasionId == o.entryId }
        val hasGift = forOccasion.any { it.status != GiftStatus.IDEA && giftIsFor(it, o) }
        val wantsGift = forOccasion.isNotEmpty() || o.type == EntryType.BIRTHDAY
        val needGift = left <= GIFT_LEAD_DAYS && wantsGift && !hasGift
        val remind = left.toInt() in remindDaysOf(o)
        // «Купить подарок» — каждый день последней недели, пока не куплен; обычное напоминание — в свои дни.
        if (remind || needGift) OccasionNotice(o, left, needGift) else null
    }.sortedBy { it.daysLeft }

    /**
     * Повод как событие ленты «Сегодня» — «когда», «что» и тип отдельно, чтобы лента не разбирала готовую строку.
     * Всё, что не день рождения, — GIFT: так различала их прежняя лента.
     */
    fun event(notice: OccasionNotice): DayEvent {
        val o = notice.occasion
        val whenText = when (notice.daysLeft) {
            1L -> tr("Завтра")
            2L -> tr("Послезавтра")
            else -> tr("Через {0} {1}", notice.daysLeft, RuText.plural(notice.daysLeft, "день", "дня", "дней"))
        }
        // Возраст — тем же шаблоном: число и форму слова («30 лет») даёт RuText.plural, и по-английски они стоят там же.
        val what = if (o.type != EntryType.BIRTHDAY) o.title else
            o.age?.let { tr("день рождения: {0}, {1} {2}", o.title, it, RuText.plural(it, "год", "года", "лет")) } ?: tr("день рождения: {0}", o.title)
        val kind = if (o.type == EntryType.BIRTHDAY) DayEvent.Kind.BIRTHDAY else DayEvent.Kind.GIFT
        return DayEvent(whenText, what + if (notice.needGift) tr(" — купить подарок") else "", kind)
    }

    /** «Через 7 дней — день рождения: Маша, 30 лет — купить подарок»: строка собирается из [event]. */
    fun describe(notice: OccasionNotice): String = event(notice).text
}

/** Горизонт плана без точной даты. */
sealed interface PlanScope {
    data object Someday : PlanScope
    data class Month(val year: Int, val month: Int) : PlanScope
    data class Year(val year: Int) : PlanScope

    companion object {
        /** Месяц в именительном падеже — заголовок горизонта («январь 2027»); по-английски — «January». */
        private fun monthName(month: Int): String = when (month) {
            1 -> tr("январь")
            2 -> tr("февраль")
            3 -> tr("март")
            4 -> tr("апрель")
            5 -> tr("май")
            6 -> tr("июнь")
            7 -> tr("июль")
            8 -> tr("август")
            9 -> tr("сентябрь")
            10 -> tr("октябрь")
            11 -> tr("ноябрь")
            // Как и прежде — список из двенадцати названий: месяц вне 1..12 — ошибка вызывающего.
            12 -> tr("декабрь")
            else -> throw IndexOutOfBoundsException("month: $month")
        }

        /** `someday`, `2026-12`, `2027`. Неизвестное — «когда-нибудь». */
        fun parse(text: String?): PlanScope {
            val t = text?.trim().orEmpty()
            Regex("""(\d{4})-(\d{1,2})""").matchEntire(t)?.let { m ->
                val month = m.groupValues[2].toInt()
                if (month in 1..12) return Month(m.groupValues[1].toInt(), month)
            }
            Regex("""\d{4}""").matchEntire(t)?.let { return Year(it.value.toInt()) }
            return Someday
        }

        fun format(scope: PlanScope): String = when (scope) {
            Someday -> "someday"
            // Цифры всегда латинские: от локали системы они зависеть не должны — горизонт читается на другом устройстве.
            is Month -> String.format(java.util.Locale.ROOT, "%04d-%02d", scope.year, scope.month)
            is Year -> scope.year.toString()
        }

        fun describe(scope: PlanScope): String = when (scope) {
            Someday -> tr("когда-нибудь")
            is Month -> "${monthName(scope.month)} ${scope.year}"
            is Year -> tr("{0} год", scope.year)
        }

        /** Порядок в списке: ближние раньше, «когда-нибудь» в конце. */
        fun sortKey(scope: PlanScope): Int = when (scope) {
            is Month -> scope.year * 100 + scope.month
            is Year -> scope.year * 100 + 99
            Someday -> Int.MAX_VALUE
        }

        /** День, который предложить при превращении плана в задачу. */
        fun suggestedDay(scope: PlanScope, today: Long): Long = when (scope) {
            Someday -> today
            is Month -> maxOf(today, LocalDate.of(scope.year, scope.month, 1).toEpochDay())
            is Year -> maxOf(today, LocalDate.of(scope.year, 1, 1).toEpochDay())
        }
    }
}
