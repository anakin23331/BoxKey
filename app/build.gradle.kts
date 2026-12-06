import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release 签名配置：优先读取根目录 keystore.properties（已 gitignore），
// 缺失时回退到环境变量（适用于 GitHub Actions CI 自动发版）。
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val releaseStoreFile = keystoreProps.getProperty("storeFile")
    ?: System.getenv("BOXKEY_KEYSTORE_PATH")
val releaseStorePassword = keystoreProps.getProperty("storePassword")
    ?: System.getenv("BOXKEY_STORE_PASSWORD")
val releaseKeyAlias = keystoreProps.getProperty("keyAlias")
    ?: System.getenv("BOXKEY_KEY_ALIAS")
val releaseKeyPassword = keystoreProps.getProperty("keyPassword")
    ?: System.getenv("BOXKEY_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFile.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "com.boxkey.vault"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.boxkey.vault"
        minSdk = 29
        targetSdk = 36
        versionCode = 29
        versionName = "0.21.5"

        // 仅保留真机架构：x86/x86_64 仅桌面模拟器使用，会额外带入整套 SQLCipher 原生库，
        // 对真机安装包纯属体积浪费。
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // 禁用 Google Play 专有依赖元数据块：利于 F-Droid / IzzyOnDroid 收录与可复现构建审计
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // 允许 Debug 与正式 Release 版在同一台真机共存，互不覆盖
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    // 导出 Room 数据库结构基线至 app/schemas/，便于开源审阅与后续迁移校验
    arg("room.schemaLocation", "$projectDir/schemas")
}

// AGP 内置的 android.kotlinOptions 已废弃，改用顶层 Kotlin DSL 配置编译器选项
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)

    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    implementation(libs.sqlcipher.android)
    implementation(libs.sqlite)

    implementation(libs.biometric)
    implementation(libs.autofill)
    implementation(libs.okhttp)

    // 扫码登录：CameraX 只做相机帧采集，ZXing core 做纯离线 QR 解码。
    // 刻意不引入 camera-mlkit / play-services-mlkit-* 之类依赖，避免运行时联网下载模型。
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.zxing.core)

    // JVM 单元测试（无需设备）：备份信封往返、7 天周期判定、局域网密码学、自动填充解析等
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
