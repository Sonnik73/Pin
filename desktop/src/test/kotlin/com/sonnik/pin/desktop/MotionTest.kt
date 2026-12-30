package com.sonnik.pin.desktop

import androidx.compose.runtime.snapshots.Snapshot
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.*
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class MotionTest {
    @Test
    fun fullMotionRequiresVisiblePaneAndFocusedWindow() {
        val options = PlannerOptions()
        val focus = mutableStateOf(true)
        val active = mutableStateOf(true)
        val pane = mutableStateOf(true)
        val window = object : WindowInfo { override val isWindowFocused get() = focus.value }
        var running = false
        Scene(320, 160, 1f) {
            CompositionLocalProvider(LocalWindowInfo provides window, LocalPlanner provides options,
                LocalWindowActive provides active.value, LocalPaneVisible provides pane.value) {
                running = ambientMotion()
            }
        }.use { scene ->
            // Сначала доставляем изменения снимка, затем даём сцене применить
            // новые CompositionLocal и перерисовать их потребителя.
            fun applyFrame() {
                Snapshot.sendApplyNotifications()
                repeat(3) { scene.render() }
            }
            assertTrue(running)
            for ((name, gate) in listOf("focus" to focus, "window" to active, "pane" to pane)) {
                gate.value = false
                applyFrame()
                assertFalse(name, running)
                gate.value = true
                applyFrame()
                assertTrue(name, running)
            }
            for (mode in MotionMode.entries) {
                options.motionMode = mode
                applyFrame()
                assertEquals(mode.name, mode == MotionMode.FULL, running)
            }
        }
    }

    @Test(timeout = 30_000)
    fun fullBackdropUsesSceneFramesAndStopsWhenMinimized() {
        val active = mutableStateOf(true)
        val window = object : WindowInfo { override val isWindowFocused = true }
        val scene = ImageComposeScene(320, 240, Density(1f)) {
            CompositionLocalProvider(LocalWindowInfo provides window) {
                PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER, active = active.value) {
                    TodayWallpaper { canvas -> Box(Modifier.fillMaxSize().then(canvas)) }
                }
            }
        }
        try {
            val first = scene.frame(0)
            repeat(90) { scene.render((it + 1) * 16_000_000L).close() }
            assertFalse(first.contentEquals(scene.frame(1500)))
            active.value = false
            val stopped = scene.frame(1600)
            assertArrayEquals(stopped, scene.frame(3600))
        } finally { scene.close() }
    }

    @Test
    fun everyIllustrationHasItsOwnMovingLightAndRespectsOpacity() {
        val time = mutableStateOf(0f)
        val opacity = mutableStateOf(1f)
        for (style in PinStyle.entries) {
            val scene = ImageComposeScene(480, 160, Density(1f)) {
                Canvas(Modifier.fillMaxSize()) {
                    SceneLights(IntSize(480, 160), style.panorama, true, Color.Cyan, opacity.value).draw(this, time.value)
                }
            }
            try {
                opacity.value = 1f
                val first = scene.frame(0)
                time.value += .091f
                assertFalse(style.name, first.contentEquals(scene.frame(16)))
                opacity.value = 0f
                val off = scene.frame(32)
                time.value += .05f
                assertArrayEquals(style.name, off, scene.frame(48))
            } finally { scene.close() }
        }
    }

    @Test
    fun lakeReflectionPassesBehindThePier() {
        val lights = SceneLights(IntSize(887, 220), Panorama.LAKE, false, Color.Cyan, 1f)
        Scene(887, 220, 1f) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color.Black)
                lights.draw(this, .135f)
            }
        }.use { window ->
            // Один блик на уровне настила, виден только левее его края.
            assertFalse(window.has(523, 192, Color.Black))
            assertTrue(window.has(554, 192, Color.Black))
        }
    }

    @Test
    fun pantherBlinksNodsAndReturnsToRest() {
        assertEquals(PantherPose(), pantherPose(0f, 1f))
        assertEquals(PantherPose(), pantherPose(1f, 1f))
        assertEquals(1f, pantherPose(.21f, 1f).blink, .01f)
        val pose = pantherPose(0f, .31f)
        assertTrue(pose.nod > 4f && pose.ears > 8f)
    }

    @Test
    fun leavingDuringCheckDoesNotLoseOrRepeatTheAction() {
        val today = 21000L
        val task = EntryEntity("task", EntryType.ONE_TIME.name, "Забрать билеты",
            dueDay = today, originalDay = today, createdAt = 1L, updatedAt = 1L)
        val data = PinData(listOf(task), emptyList(), emptyList(), emptyList(), emptyMap())
        val actions = mutableListOf<String>()
        val options = PlannerOptions()
        val callbacks = Actions(toggle = { entry, checked -> if (checked) actions += entry.id })
        Scene(360, 110, 1f) {
            PinTheme(dark = true, style = PinStyle.CLASSIC) {
                CompositionLocalProvider(LocalActions provides callbacks, LocalPlanner provides options) {
                    HeldRows(data, today) { shown ->
                        TaskCard(task.toSnapshot()!!, task, shown, today)
                    }
                }
            }
        }.use { window ->
            // Закрываем окно сразу после щелчка по галочке, не дожидаясь таймера списка.
            window.click(28, 24)
        }
        assertEquals(listOf(task.id), actions)
    }

    @Test
    fun taskMarkAndWrappedStrikeSettleInBothMotionModesAndAreImmediateWhenOff() {
        for (mode in MotionMode.entries) {
            val options = PlannerOptions().apply { motionMode = mode }
            val checked = mutableStateOf(false)
            val scene = ImageComposeScene(190, 130, Density(1f)) {
                CompositionLocalProvider(LocalPlanner provides options) {
                    Column {
                        CompletionTick(checked.value, Color.Green)
                        TaskTitle("Заказать билеты на поезд и выбрать места", checked.value, Modifier.width(148.dp), color = Color.White)
                    }
                }
            }
            try {
                val start = scene.frame(0)
                checked.value = true
                scene.frame(20)
                val mid = scene.frame(115)
                val end = scene.frame(470)
                assertFalse(start.contentEquals(end))
                assertEquals(mode.name, mode == MotionMode.OFF, mid.contentEquals(end))
                assertArrayEquals(end, scene.frame(580))
            } finally { scene.close() }
        }
    }

    private fun ImageComposeScene.frame(ms: Long): ByteArray {
        Snapshot.sendApplyNotifications()
        val time = ms * 1_000_000L
        render(time).close()
        return render(time).use { image ->
            image.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }
        }
    }
}
