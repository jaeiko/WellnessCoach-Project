plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.samsung.health.multisensortracking"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.samsung.health.mysteps"
        minSdk = 30
        targetSdk = 36
        versionCode = 14
        versionName = "2.3.1"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    useLibrary("wear-sdk")
    sourceSets["main"].kotlin.srcDir("../wear-link/src/main/java")
    sourceSets["main"].res.srcDir("../wear-link/src/main/res")
    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.wear:wear:1.4.0")
    implementation(files("libs/samsung-health-sensor-api-1.4.0.aar"))
    implementation(libs.core.ktx)
    implementation(libs.play.services.wearable)
    implementation(libs.gson)
    implementation("androidx.health:health-services-client:1.1.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("com.google.android.material:material:1.14.0")

}
