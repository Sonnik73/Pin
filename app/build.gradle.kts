import java.time.Duration
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Версия и код версии задаются в gradle.properties.
val appVersion = providers.gradleProperty("appVersion").get()
val appVersionCode = providers.gradleProperty("appVersionCode").get().toInt()

// Ключ подписи — тот же, что у SonnikToPower и Крепости (секреты GitHub Actions).
// Только с общим ключом Крепость получает разрешение читать данные задач.
// -Pfdroid=true сохраняет обычные задачи и пути APK для сборок GitHub.
val fdroid = providers.gradleProperty("fdroid").orNull?.toBooleanStrict() ?: false
val signingStoreFile = if (fdroid) null else System.getenv("SIGNING_STORE_FILE")

android {
    namespace = "com.sonnik.pin"
    compileSdk = 35
    sourceSets.getByName("main").java.srcDir(if (fdroid) "src/fdroid/java" else "src/github/java")
    if (fdroid) {
        sourceSets.getByName("release").manifest.srcFile("src/fdroid/AndroidManifest.xml")
        sourceSets.getByName("debug").manifest.srcFile("src/fdroid/AndroidManifest.xml")
    }

    // Пользователь меняет язык внутри Pin без повторной установки.
    bundle.language.enableSplit = false

    defaultConfig {
        applicationId = "com.sonnik.pin"
        buildConfigField("boolean", "FDROID", fdroid.toString())
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
        // Языки приложения — русский и английский; локали библиотек (десятки) в APK не тащим.
        resourceConfigurations += listOf("ru", "en")
    }

    signingConfigs {
        if (signingStoreFile != null) {
            create("sonnik") {
                storeFile = file(signingStoreFile)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 вырезает неиспользуемый код (Compose, Material, play-services) — APK вдвое меньше.
            // Правила для библиотек (Room, WorkManager, kotlinx-serialization) идут внутри самих библиотек.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Без секретов релиз подписывается отладочным ключом, чтобы APK можно было поставить.
            signingConfig = if (fdroid) null else if (signingStoreFile != null) {
                signingConfigs.getByName("sonnik")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    // Журнал изменений (changelog/*.md) встраивается в приложение — экран «История версий».
    sourceSets.getByName("main").assets.srcDir("$rootDir/changelog")

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)
    // Только для входа в Google Диск (Authorization API, область drive.file).
    if (!fdroid) implementation(libs.play.services.auth)
    // Только для блокировки при открытии: окно подтверждения системы (отпечаток, лицо или PIN телефона).
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}

tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(8))
    // Скриншоты — часть входов: иначе прогон без них попадёт в кэш, и ручная сборка скриншотов не перерисует.
    inputs.property("screenshots", System.getenv("SCREENSHOTS") ?: "")
    // Экранные тесты по требованию (PIN_UI=1) — по той же причине.
    inputs.property("ui", System.getenv("PIN_UI") ?: "")
    // … и каждый класс в своём процессе: настоящему приложению мешает другое такое же в том же JVM, поэтому все экранные
    // классы пускают одной командой — Gradle перезапускает процесс на каждом классе.
    if (System.getenv("PIN_UI") == "1") forkEvery = 1
    inputs.property("exchange", System.getenv("PIN_EXCHANGE") ?: "")
    // Для отдельного прогона под нагрузкой нужен запас памяти.
    inputs.property("load", System.getenv("PIN_LOAD") ?: "")
    if (System.getenv("PIN_LOAD") == "1") maxHeapSize = "3g"
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
}
