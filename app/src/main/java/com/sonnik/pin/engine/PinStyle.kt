package com.sonnik.pin.engine

/** Имена сохраняются локально на каждом устройстве. Стиль не входит в синхронизацию. */
enum class PinStyle {
    ENAMEL, NORTH, NOTEBOOK, HACKER, SOFT, CLASSIC;

    val title: String get() = when (this) {
        ENAMEL -> tr("Эмаль")
        NORTH -> tr("Север")
        NOTEBOOK -> tr("Блокнот")
        HACKER -> tr("Хакер")
        SOFT -> tr("Мягкий объём")
        CLASSIC -> tr("Классический")
    }

    val raised get() = this == SOFT || this == ENAMEL || this == NORTH
    val illustrated get() = this != CLASSIC && this != SOFT

    companion object {
        // До 1.29 включительно был только флаг soft_depth. Классический выбор сохраняем.
        fun restore(name: String?, oldDepth: Boolean): PinStyle =
            entries.firstOrNull { it.name == name } ?: if (oldDepth) ENAMEL else CLASSIC
    }
}
