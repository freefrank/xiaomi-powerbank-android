import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.xiaomipb.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.xiaomipb.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "0.2.0"
    }

    // 正式签名：优先读环境变量（CI），否则读仓库根目录的 keystore.properties（已被 git 忽略）。
    // 两者都没有时 release 用 debug key 签名，方便直接安装。
    // 以后的版本必须一直用同一个 key 签名，Android 才允许覆盖安装更新。
    val props = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    fun signing(env: String, prop: String): String? = System.getenv(env) ?: props.getProperty(prop)
    val ks = signing("XPB_KEYSTORE", "storeFile")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (ks != null) {
            create("release") {
                storeFile = ks
                storePassword = signing("XPB_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signing("XPB_KEY_ALIAS", "keyAlias") ?: "xiaomipb"
                keyPassword = signing("XPB_KEY_PASSWORD", "keyPassword") ?: storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
        compose = true
        aidl = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Shizuku：用 shell 身份执行 dumpsys usb set-port-roles，一键把手机切成 USB 主机
    val shizuku = "13.1.5"
    implementation("dev.rikka.shizuku:api:$shizuku")
    implementation("dev.rikka.shizuku:provider:$shizuku")

    testImplementation("junit:junit:4.13.2")
}
