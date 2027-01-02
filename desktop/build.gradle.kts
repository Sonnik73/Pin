import org.gradle.api.tasks.JavaExec
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

val appVersion = providers.gradleProperty("appVersion").get()
val appVersionCode = providers.gradleProperty("appVersionCode").get().toInt()
// Один AppUserModelID у процесса и обоих ярлыков MSI. Не менять между выпусками.
val windowsAppId = "Sonnik.Pin"

// Тёмная системная планка окна (TitleBar.kt) вызывает dwmapi и user32 механизмом самой JDK 21 — без библиотек. Безымянному
// модулю программы нужно разрешение вызывать из него в систему (`--enable-native-access`): без ключа JDK 21 печатает
// предупреждение при каждом запуске. Ключ — во всех запусках (окно разработки, проба в тестах, установщик).
val titleBarJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")

// Общий код с телефоном: ядро (engine), сущности, правила правок (Change, TaskEdits, RecordEdits), формат .md и архив Pin.zip — те же файлы, без копий в репозитории.
val sharedSources = tasks.register<Sync>("sharedSources") {
    from("$rootDir/app/src/main/java") {
        include("com/sonnik/pin/engine/**")
        include(
            "com/sonnik/pin/data/NotePrint.kt", "com/sonnik/pin/data/Notebook.kt", "com/sonnik/pin/data/ChatNotes.kt", "com/sonnik/pin/data/Documents.kt", "com/sonnik/pin/data/Entities.kt", "com/sonnik/pin/data/MdFiles.kt", "com/sonnik/pin/data/Archive.kt",
            "com/sonnik/pin/data/Change.kt", "com/sonnik/pin/data/TaskEdits.kt", "com/sonnik/pin/data/TaskMerge.kt", "com/sonnik/pin/data/RecordEdits.kt", "com/sonnik/pin/data/RecordMerge.kt", "com/sonnik/pin/data/PersonContacts.kt", "com/sonnik/pin/data/Printout.kt",
            "com/sonnik/pin/data/Assignments.kt", "com/sonnik/pin/data/EntryLists.kt", "com/sonnik/pin/data/AesZip.kt", "com/sonnik/pin/data/SecretArchive.kt",
            "com/sonnik/pin/data/ImportEdits.kt", "com/sonnik/pin/data/IcsExport.kt",
        )
        include("com/sonnik/pin/ui/ContactFields.kt", "com/sonnik/pin/ui/SyncConflicts.kt", "com/sonnik/pin/ui/FeedbackSection.kt", "com/sonnik/pin/ui/Palettes.kt", "com/sonnik/pin/ui/PaletteTypography.kt", "com/sonnik/pin/ui/SoftDepth.kt", "com/sonnik/pin/ui/UiScale.kt", "com/sonnik/pin/ui/Planner*.kt", "com/sonnik/pin/ui/Icons.kt", "com/sonnik/pin/ui/MomentCards.kt", "com/sonnik/pin/ui/HistoryBlock.kt")
    }
    into(layout.buildDirectory.dir("shared"))
}

// Данные и отчёт проверки нагрузкой, тесты общих правил правок, листа печати, записи на сегодня и все проверки ядра —
// общие с тестами телефона: ядро собирается в Windows из тех же файлов, значит и проверяется теми же тестами.
val sharedTestSources = tasks.register<Sync>("sharedTestSources") {
    from("$rootDir/app/src/test/java") {
        include("com/sonnik/pin/data/ArchiveSample.kt", "com/sonnik/pin/ui/VisualCase.kt", "com/sonnik/pin/ui/WallpaperChecks.kt",
            "com/sonnik/pin/ui/PaletteContrastTest.kt", "com/sonnik/pin/ui/PlannerLinkInputTest.kt",
            "com/sonnik/pin/ui/PlannerNoteGraphLayoutTest.kt", "com/sonnik/pin/ui/PlannerStatsTest.kt")
        include("com/sonnik/pin/engine/**")
        include(
            "com/sonnik/pin/data/NotebookTest.kt", "com/sonnik/pin/data/ChatNotesTest.kt", "com/sonnik/pin/data/LoadData.kt", "com/sonnik/pin/data/TaskEditsTest.kt", "com/sonnik/pin/data/TaskMergeTest.kt", "com/sonnik/pin/data/RecordEditsTest.kt", "com/sonnik/pin/data/PersonContactsTest.kt",
            "com/sonnik/pin/data/PrintoutTest.kt", "com/sonnik/pin/data/AssignmentsTest.kt", "com/sonnik/pin/data/SettleTest.kt", "com/sonnik/pin/data/MdFilesTest.kt",
            "com/sonnik/pin/data/AesZipTest.kt", "com/sonnik/pin/data/SecretArchiveTest.kt",
            "com/sonnik/pin/data/ImportEditsTest.kt", "com/sonnik/pin/data/IcsExportTest.kt",
        )
    }
    into(layout.buildDirectory.dir("sharedTest"))
}

// Версия для экрана «О программе» — из gradle.properties, как у телефона.
val versionSource = tasks.register("versionSource") {
    val out = layout.buildDirectory.dir("version")
    inputs.property("version", appVersion)
    inputs.property("versionCode", appVersionCode)
    inputs.property("windowsAppId", windowsAppId)
    outputs.dir(out)
    doLast {
        val f = out.get().file("com/sonnik/pin/desktop/Version.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            "package com.sonnik.pin.desktop\n\nconst val APP_VERSION = \"$appVersion\"\n" +
                "const val APP_VERSION_CODE = $appVersionCode\ninternal const val WINDOWS_APP_ID = \"$windowsAppId\"\n",
        )
    }
}

// «Что нового» в программе — тот же журнал изменений, что у телефона.
tasks.named<ProcessResources>("processResources") {
    from("$rootDir/app/src/main/res") { include("font/manrope_*.ttf") }
    from("$rootDir/app/src/main/assets/Manrope-OFL.txt")
    from("$rootDir/app/src/main/res/drawable-nodpi") { include("hacker_city.png", "panorama_*.webp") }
    from("$rootDir/changelog/changelog_ru.md")
    from("$rootDir/changelog/changelog_en.md")
}

kotlin {
    jvmToolchain(21)
    sourceSets.named("main") {
        kotlin.srcDir(sharedSources)
        kotlin.srcDir(versionSource)
    }
    sourceSets.named("test") { kotlin.srcDir(sharedTestSources) }
}

tasks.withType<Test>().configureEach {
    // Снимки экранов и проверка нагрузкой — часть входов: иначе прогон без них попадёт в кэш, и снимки не перерисуются.
    inputs.property("screenshots", System.getenv("SCREENSHOTS") ?: "")
    inputs.property("exchange", System.getenv("PIN_EXCHANGE") ?: "")
    inputs.property("load", System.getenv("PIN_LOAD") ?: "")
    inputs.property("frames", System.getenv("PIN_FRAMES") ?: "")
    if (System.getenv("PIN_LOAD") == "1") maxHeapSize = "2g"
    // Проба в настоящем окне проверяет и системную планку (TitleBar.kt): тестам нужны те же ключи JDK, что и программе.
    jvmArgs(titleBarJvmArgs)
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.androidx.room.common)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "com.sonnik.pin.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8") + titleBarJvmArgs
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Pin"
            // MSI понимает только версии вида X.Y.Z с X > 0: код версии растёт с каждым выпуском.
            packageVersion = "1.0.$appVersionCode"
            // Только латиница: WiX собирает установщик в кодовой странице 1252.
            description = "Pin - tasks, birthdays and plans"
            vendor = "Sonnik"
            // Без данных локалей java.time выдаёт «Dec» и «Sat» даже при явном выборе русского языка.
            modules("java.prefs", "java.desktop", "java.net.http", "jdk.localedata")
            windows {
                // Постоянный код обновления: новая версия ставится поверх старой, а не рядом.
                upgradeUuid = "3251eb79-fbe8-4753-8106-858bf6ff3367"
                menuGroup = "Pin"
                shortcut = true
                menu = true
                perUserInstall = true
                dirChooser = false
                iconFile.set(project.file("icons/pin.ico"))
            }
        }
    }
}

// В общей среде MSI и Portable оставляем данные только для языков Pin.
tasks.withType<AbstractJLinkTask>().configureEach {
    freeArgs.add("--include-locales=en,ru")
}

// jpackage не задаёт свойства ярлыков. Добавляем их в пакет при сборке, до подписания и вычисления SHA-256.
val shortcutScript = layout.projectDirectory.file("windows/Set-ShortcutIdentity.ps1").asFile
tasks.withType<AbstractJPackageTask>().configureEach {
    if (targetFormat == TargetFormat.Msi) {
        inputs.file(shortcutScript)
        inputs.property("windowsAppId", windowsAppId)
        doLast {
            val msi = destinationDir.get().asFile.listFiles().orEmpty().single { it.extension.equals("msi", true) }
            val powershell = File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe")
            val result = ProcessBuilder(
                powershell.path, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "RemoteSigned",
                "-File", shortcutScript.path, "-Msi", msi.absolutePath, "-AppId", windowsAppId,
            ).redirectErrorStream(true).start()
            val output = result.inputStream.bufferedReader().use { it.readText() }
            check(result.waitFor() == 0) { "MSI shortcut properties: $output" }
        }
    }
}

// Окно разработки из Gradle: в `run` из jvmArgs плагина Compose попадают только свойства -D (задание запускается без этих ключей),
// поэтому ключи добавляются перед самым запуском задания.
tasks.withType<JavaExec>().configureEach { if (name == "run") doFirst { jvmArgs(titleBarJvmArgs) } }

// Use the same jpackage image and bundled JRE as MSI. Only the ZIP launcher enables the file profile.
val portableImage = layout.buildDirectory.dir("compose/binaries/main/app/Pin")
val portableExe = layout.buildDirectory.file("portable-launcher/Pin.exe")
val portableLauncher = tasks.register<Exec>("portableLauncher") {
    dependsOn("createDistributable")
    val script = layout.projectDirectory.file("windows/Set-PortableEncoding.ps1").asFile
    val source = portableImage.map { it.file("Pin.exe") }
    inputs.files(script, source)
    outputs.file(portableExe)
    doFirst {
        val powershell = File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe")
        commandLine(
            powershell.path, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "RemoteSigned",
            "-File", script.path, "-Source", source.get().asFile.path, "-Destination", portableExe.get().asFile.path,
        )
    }
}

tasks.register<Zip>("packagePortable") {
    group = "distribution"
    description = "Build the self-contained Windows ZIP for Pin Portable"
    dependsOn(portableLauncher)
    archiveFileName.set("Pin-$appVersion-Portable.zip")
    destinationDirectory.set(layout.buildDirectory.dir("portable"))
    from(portableExe) { into("Pin-Portable") }
    from(portableImage) {
        into("Pin-Portable")
        exclude("Pin.exe")
        filteringCharset = "UTF-8"
        filesMatching("**/Pin.cfg") {
            filter { line: String ->
                if (line.trim() == "[JavaOptions]") "$line\njava-options=-Dpin.portable=true" else line
            }
        }
    }
    doFirst {
        check(portableImage.get().file("app/Pin.cfg").asFile.readLines().count { it.trim() == "[JavaOptions]" } == 1)
    }
}
