package com.sonnik.pin.desktop

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Properties
import java.util.prefs.AbstractPreferences
import java.util.prefs.Preferences

/** Only the launcher in the portable ZIP opts in. Never infer the profile from the working directory. */
internal class PortableHome(exe: File) {
    private val root = requireNotNull(exe.toPath().normalize().parent).also { require(it.isAbsolute) }
    val data = root.resolve("data").toFile()
    val copies = data.resolve("local")
    val updates = data.resolve("updates")
    val attachments = data.resolve("attachments")

    // Use the same stable identity in the settings and in the local copy, including pending edits.
    // Cloud/network files outside the distribution keep their explicit absolute paths.
    fun storePath(path: String): String {
        val file = File(path).toPath().normalize()
        return if (file.startsWith(root)) "./" + root.relativize(file).toFile().invariantSeparatorsPath else path
    }

    fun openPath(value: String): String? {
        if (!value.startsWith("./")) return value.takeIf { File(it).isAbsolute }
        val file = root.resolve(value.drop(2)).normalize()
        return file.takeIf { it.startsWith(root) && it != root }?.toString()
    }

    private val nodes = mutableMapOf<String, Preferences>()

    @Synchronized
    fun preferences(name: String): Preferences = nodes.getOrPut(name) {
        require(name in listOf("settings", "secrets", "focus"))
        PortablePreferences(data.resolve("$name.properties"))
    }

    fun prepare() {
        Files.createDirectories(data.toPath())
        Files.delete(Files.createTempFile(data.toPath(), "write-", ".tmp"))
        // Fail visibly on a broken profile instead of starting with defaults and overwriting it.
        for (name in listOf("settings", "secrets", "focus")) preferences(name)
    }
}

internal object Portable {
    val home: PortableHome? = if (java.lang.Boolean.getBoolean("pin.portable")) {
        PortableHome(File(requireNotNull(System.getProperty("jpackage.app-path"))))
    } else null
    val enabled: Boolean get() = home != null
}

internal fun pinPreferences(name: String = "settings"): Preferences {
    Portable.home?.let { return it.preferences(name) }
    val base = Preferences.userRoot().node("com/sonnik/pin")
    return if (name == "settings") base else base.node(name)
}

/** A single flat preferences node. The same lock guards changes and flush in AbstractPreferences. */
private class PortablePreferences(private val file: File) : AbstractPreferences(null, "") {
    private val values = Properties()
    private var dirty = false

    init { syncSpi() }

    override fun getSpi(key: String): String? = values.getProperty(key)
    override fun putSpi(key: String, value: String) {
        if (values.setProperty(key, value) != value) dirty = true
    }
    override fun removeSpi(key: String) {
        if (values.remove(key) != null) dirty = true
    }
    override fun keysSpi(): Array<String> = values.stringPropertyNames().toTypedArray()
    override fun childrenNamesSpi(): Array<String> = emptyArray()
    override fun childSpi(name: String): AbstractPreferences = throw UnsupportedOperationException()
    override fun removeNodeSpi() = throw UnsupportedOperationException()
    override fun syncSpi() {
        flushSpi()
        if (file.exists()) file.inputStream().use { values.clear(); values.load(it) }
    }

    override fun flushSpi() {
        if (!dirty) return
        val target = file.toPath()
        val tmp = Files.createTempFile(target.parent, "prefs-", ".tmp")
        try {
            Files.newOutputStream(tmp).use { values.store(it, "Pin Portable") }
            try {
                Files.move(tmp, target, ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, target, REPLACE_EXISTING)
            }
            dirty = false
        } finally {
            Files.deleteIfExists(tmp)
        }
    }
}
