plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tafrigh.live"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tafrigh.live"
        minSdk = 29          // Android 10: أقل نسخة بتسمح نسمع صوت البرامج التانية
        targetSdk = 35
        versionCode = 10
        versionName = "1.9"
        // مفتاح Groq مدمج (من GitHub Secrets وقت البناء)
        buildConfigField("String", "GROQ_KEY", "\"${System.getenv("GROQ_KEY") ?: ""}\"")
        buildConfigField("String", "GEMINI_KEY", "\"${System.getenv("GEMINI_KEY") ?: ""}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // مفتاح توقيع ثابت: هيك التحديثات بتنزل فوق النسخة القديمة
    signingConfigs {
        create("fixed") {
            storeFile = file("tafrigh.keystore")
            storePassword = "tafrigh123"
            keyAlias = "tafrigh"
            keyPassword = "tafrigh123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}
