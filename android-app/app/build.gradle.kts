plugins {
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.parcelize)
    alias(libs.plugins.ksp)
    alias(libs.plugins.compose.compiler)
    id("com.google.gms.google-services")
}

android {
    namespace = "com.samsung.health.mysteps"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        minSdk = 30
        targetSdk = 36
        versionName = "2.0"
        versionCode = 2
        val demo = providers.gradleProperty("wellnessDemo").orNull == "true"
        buildConfigField("boolean", "WELLNESS_DEMO", demo.toString())
        val apiUrl = providers.gradleProperty("wellnessApiUrl").orNull ?: "http://10.0.2.2:8000/"
        require(apiUrl.endsWith("/")) { "wellnessApiUrl must end with /" }
        require(apiUrl.startsWith("https://") || demo) { "Live builds require HTTPS wellnessApiUrl" }
        buildConfigField("String", "WELLNESS_API_URL", "\"$apiUrl\"")
        manifestPlaceholders["wellnessCleartext"] = demo.toString()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

    sourceSets["main"].assets.srcDir("../../mobile-ui")

    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

    kotlin {
        jvmToolchain {
            languageVersion.set(JavaLanguageVersion.of(17))
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))
    implementation(libs.core.ktx)

    implementation(files("libs/samsung-health-data-api-1.0.0.aar"))

    implementation(platform("com.google.firebase:firebase-bom:33.1.0"))
    implementation("com.google.firebase:firebase-auth-ktx")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    implementation("com.google.firebase:firebase-firestore-ktx")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    //compose
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)
    debugImplementation(libs.ui.test.manifest)
    implementation(libs.ui)
    implementation(libs.ui.graphics)
    implementation(libs.ui.tooling.preview)
    debugImplementation(libs.ui.tooling)
    implementation(libs.material3)
    implementation(libs.activity.compose)
    //tests
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation(libs.mockk)
    testImplementation(libs.junit)
    testImplementation(libs.slf4j)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(libs.junit.ktx)
    androidTestImplementation(libs.ui.test.junit4)

    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.lifecycle.viewmodel.compose)

    // WorkManager 라이브러리
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("androidx.hilt:hilt-work:1.2.0")
    ksp("androidx.hilt:hilt-compiler:1.2.0")

    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")

    implementation("androidx.compose.material:material-icons-extended:1.6.8")

    implementation(libs.gson)
    //hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
