plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "com.sideroca.shinian"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sideroca.shinian"
        minSdk = 26
        targetSdk = 34
        versionCode = 383
        versionName = "2.7.81-B218"
    }

    signingConfigs {
        getByName("debug") {
            // 固定签名密钥随仓库保存：任何环境构建的 APK 均可互相覆盖安装
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.sqliteMode", "LEGACY")
            it.systemProperty("robolectric.graphicsMode", "LEGACY")
            // 完整套件（500+ 测试含大量 Robolectric Activity/Canvas）默认 512m 堆容易在代理/资源类初始化时 OOM
            it.maxHeapSize = "2g"
            // Robolectric 每个测试沙箱类加载器/动态代理较多；定期换测试 JVM，避免 jdk.proxy 初始化耗尽
            it.forkEvery = 16
        }
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        disable.addAll(
            setOf(
                "HardcodedText", "SetTextI18n",
                "IconLauncherShape", "MonochromeLauncherIcon",
                "OldTargetApi", "ChromeOsAbiSupport",
                "ButtonStyle", "Autofill", "Overdraw",
                "GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable"
            )
        )
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("com.airbnb.android:lottie:6.6.0")
    kapt("androidx.room:room-compiler:2.6.1")
}
