import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

// 敏感配置（机器人 AppID/Secret）从 local.properties 读取，不进版本库。
// 未配置时为空字符串，App 内需在设置页手动填写，避免把凭据写死在源码里。
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun localProp(key: String): String = localProps.getProperty(key).orEmpty()

android {
    namespace = "com.studyschedule.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.studyschedule.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "BOT_APP_ID", "\"${localProp("BOT_APP_ID")}\"")
        buildConfigField("String", "BOT_APP_SECRET", "\"${localProp("BOT_APP_SECRET")}\"")
    }

    signingConfigs {
        // 仓库不附带 keystore：只有存在工程内 debug.keystore 时才用它签名，
        // 否则回落到 Android Studio / Gradle 默认的 debug keystore，保证 clone 下来就能构建。
        if (rootProject.file("debug.keystore").exists()) {
            create("localDebug") {
                storeFile = rootProject.file("debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("localDebug")?.let { signingConfig = it }
        }
        release {
            // 有工程内 keystore 时用它签名（与 debug 同签名，便于覆盖安装）；
            // 否则生成未签名包，由使用者自行签名。
            signingConfigs.findByName("localDebug")?.let { signingConfig = it }
            // R8：代码压缩 + 资源裁剪。保持规则见 proguard-rules.pro，
            // 重点保留 WorkManager 反射构造的 Worker、通知监听服务、序列化器与 ML Kit。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    lint {
        // 实测 lintVital 占 release 构建约 70% 时间（99s/143s），而 R8 只要 3s。
        // 每次 push 都跑不划算，改为只在 PR 与手动触发时跑（见 workflow）。
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    // LocalLifecycleOwner 的新位置（Compose 1.7+ 已从 ui 包迁出）
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.4")

    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jsoup:jsoup:1.17.2")

    debugImplementation(composeBom)
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}

// 让单元测试的 println 与断言消息出现在 CI 日志里
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
