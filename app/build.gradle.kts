plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "uk.co.rebuttalchat.rebuttal"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "uk.co.rebuttalchat.rebuttal"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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
    sourceSets {
        getByName("main") {
            java.directories.add("../protocol")
        }
    }
    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.androidx.drawerlayout)
    implementation(libs.okhttp)
    implementation(libs.glide)
    implementation(libs.stream.webrtc.android)
    implementation(libs.segmentation.selfie)
    implementation(libs.zxing.android.embedded)
    implementation(libs.androidsvg.aar)

    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
    annotationProcessor(libs.compiler)
}
