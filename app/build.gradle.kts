import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.island.quiz"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.island.quiz"
        minSdk = 26
        targetSdk = 35
        versionCode = 178
        versionName = "1.85"
    }

    defaultConfig {
        ndk {
            // Vosk 的 .so 只保留主流手机架构，避免把 x86 也打进包里
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    androidResources {
        // 离线语音模型是二进制权重，压缩后再解压既慢又吃内存
        noCompress += listOf("mdl", "fst", "txt", "conf", "dict", "mat", "dubm", "ie", "pdf")
    }

    // 正式签名：密钥与密码在项目根目录 keystore.properties（勿提交到公开仓库、勿删！丢了它应用就无法发更新）
    // -PnoSign：跳过正式签名（产出 unsigned 包，用于手动打 debug 兼容版），不传则自动正式签名
    val skipSign = project.hasProperty("noSign")
    val ksProps = Properties().apply {
        if (skipSign) return@apply
        val f = rootProject.file("keystore.properties")
        if (f.exists()) FileInputStream(f).use { load(it) }
    }
    signingConfigs {
        create("release") {
            if (ksProps.isNotEmpty()) {
                storeFile = rootProject.file(ksProps.getProperty("storeFile"))
                storePassword = ksProps.getProperty("storePassword")
                keyAlias = ksProps.getProperty("keyAlias")
                keyPassword = ksProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (ksProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { t ->
                t.systemProperty("robolectric.dependency.dir", "/home/agentuser/robo-cache")
                t.systemProperty("java.io.tmpdir", "/home/agentuser/robo-tmp")
            }
        }
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    implementation("ru.noties:jlatexmath-android:0.1.0")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test:monitor:1.7.1")
    testImplementation("androidx.test:runner:1.6.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.7.8")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.7.8")
    testImplementation("androidx.compose.ui:ui-test:1.7.8")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("dev.chrisbanes.haze:haze:1.6.10")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    // 离线语音识别：Vosk 引擎 + JNA 桥接（本地 AAR，构建不需要联网拉依赖）
    implementation(files("libs/vosk-android-0.3.47.aar"))
    implementation(files("libs/jna-5.12.1.aar"))
    // 单元测试（判分引擎等纯逻辑）
    testImplementation("junit:junit:4.13.2")
    // JVM 真实现 org.json，覆盖 android.jar 里的 stub（OnlineUpdate 清单解析单测用）
    testImplementation("org.json:json:20240303")
}
