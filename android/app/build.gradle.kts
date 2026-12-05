plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.example.mirror"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.mirror"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0-normal"
    }

    // 平台密钥仅在 signing/platform.jks 存在时接入；缺失时 system 变体仍可用 debug 签名编译，
    // 但真机验证 CAPTURE_VIDEO_OUTPUT 前必须补上该文件或用 apksigner 重签（见 README）。
    signingConfigs {
        if (file("../signing/platform.jks").exists()) {
            create("platform") {
                storeFile = file("../signing/platform.jks")
                storePassword = "android"
                keyAlias = "platform"
                keyPassword = "android"
            }
        }
    }
    val platformSigning = signingConfigs.findByName("platform")

    flavorDimensions += "capture"
    productFlavors {
        create("normal") {
            dimension = "capture"
            applicationIdSuffix = ".normal"
            manifestPlaceholders["fgsType"] = "mediaProjection"
        }
        create("system") {
            dimension = "capture"
            applicationIdSuffix = ".system"
            versionName = "1.0-system"
            manifestPlaceholders["fgsType"] = "specialUse"
            if (platformSigning != null) signingConfig = platformSigning
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core"))
    // flavor 专属 configuration 由 AGP 动态创建，Kotlin DSL 不会生成类型安全访问器，
    // 必须用字符串形式注册（等价于 Groovy 的 normalImplementation / systemImplementation）。
    add("normalImplementation", project(":capture-normal"))
    add("systemImplementation", project(":capture-system"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.koin.android)
}
