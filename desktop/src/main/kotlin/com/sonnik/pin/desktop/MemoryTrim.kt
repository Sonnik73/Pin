package com.sonnik.pin.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay

/** Чем занята программа в эту секунду — от этого зависит, можно ли остановить её на уборку мусора. */
internal enum class Away {
    /** В окне работают: какое-нибудь окно Pin в фокусе. */
    WORKING,
    /** Окно открыто, но им не пользуются — или на экране карточки напоминаний: их читают и по ним щёлкают. */
    UNFOCUSED,
    /** Окна не видно: Pin в трее или окно свёрнуто. */
    HIDDEN,
}

/**
 * Когда пора убирать мусор в фоне. Java не спешит отдавать память: после загрузки файла и первой отрисовки в куче
 * остаются обрезки разбора, и программа держит их, пока её не тронут, — на пяти годах данных это 690 МБ вместо 410.
 * Уборка — полная, с остановкой всех потоков на долю секунды, поэтому только тогда, когда программой не пользуются:
 * в трее или свёрнуто — через [hiddenQuietMillis] без перерыва, открыто, но без фокуса — через [unfocusedQuietMillis]:
 * в открытое окно могут вернуться в любой момент, и десять минут — достаточная уверенность, что о нём забыли.
 * После каждой активности — загрузки, правки, работы в окне — мусор убирается снова, но не чаще раза в [minBetweenMillis]:
 * тому, кто то уходит в трей, то возвращается, не нужны остановки каждые полминуты.
 * Здесь нет ни окон, ни часов — решение проверяется тестами, а [TrimWhenIdle] лишь приносит ему состояние программы.
 */
internal class IdleTrim(
    private val hiddenQuietMillis: Long = 20_000,
    private val unfocusedQuietMillis: Long = 10 * 60_000,
    private val minBetweenMillis: Long = 5 * 60_000,
) {
    private var away = Away.WORKING
    private var awaySince = 0L
    private var seenActivity = 0L
    /** С прошлой уборки снова было чем намусорить: загрузка, правка или работа в окне. */
    private var dirty = true
    private var lastTrim: Long? = null

    /**
     * Вызывается раз в секунду; [now] — монотонные миллисекунды. [activity] — сколько раз данные загрузились или
     * поменялись. Вернул true — пора убирать мусор; до следующей активности уборки не будет.
     */
    fun tick(now: Long, away: Away, activity: Long): Boolean {
        if (activity != seenActivity) {
            seenActivity = activity
            dirty = true
        }
        if (away == Away.WORKING) {
            // В окне работали — после следующего ухода мусор убирается снова.
            dirty = true
            this.away = away
            return false
        }
        // Отсчёт ведётся с последней смены положения: к окну вернулись или его развернули — счёт начинается заново.
        if (away != this.away) awaySince = now
        this.away = away
        val quiet = if (away == Away.HIDDEN) hiddenQuietMillis else unfocusedQuietMillis
        val last = lastTrim
        if (!dirty || now - awaySince < quiet || (last != null && now - last < minBetweenMillis)) return false
        lastTrim = now
        dirty = false
        return true
    }
}

/**
 * Положение программы по трём фактам: [hidden] — окно в трее или свёрнуто; [cards] — на экране карточки напоминаний;
 * [focused] — какое-нибудь окно Pin в фокусе (окно правки и диалоги — тоже окна Pin).
 */
internal fun awayOf(hidden: Boolean, cards: Boolean, focused: Boolean): Away = when {
    // В окне работают: focused проверяется первым — иначе окно правки или главное окно в фокусе с висящей карточкой
    // в углу считалось бездействием, и через десять минут посреди набора текста могла пойти уборка мусора.
    focused -> Away.WORKING
    // Карточки напоминаний фокуса не получают, но по ним щёлкают: пока они на экране, к программе могут обратиться —
    // и это не «двадцать секунд в трее», а те же десять минут без участия.
    cards -> Away.UNFOCUSED
    hidden -> Away.HIDDEN
    else -> Away.UNFOCUSED
}

/**
 * Убирает мусор, когда программой не пользуются. [hidden] — окна не видно (Pin в трее или оно свёрнуто);
 * [cards] — на экране окно с карточками напоминаний; [activity] — сколько раз данные загрузились или поменялись.
 * Живёт в главном окне и не останавливается, когда то уходит в трей или перестаёт перерисовываться.
 * Уборка идёт прямо в этом цикле, на потоке событий окна: она и так останавливает все потоки, и этот ждёт её со всеми.
 */
@Composable
internal fun TrimWhenIdle(hidden: () -> Boolean, cards: () -> Boolean, activity: () -> Long) {
    LaunchedEffect(Unit) {
        val trim = IdleTrim()
        val focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
        while (true) {
            delay(1_000)
            val away = awayOf(hidden(), cards(), focus.activeWindow != null)
            if (trim.tick(System.nanoTime() / 1_000_000, away, activity())) System.gc()
        }
    }
}
