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
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}
val protocolCompileOnly by configurations.creating

val compileProtocol = tasks.register<JavaCompile>("compileProtocol") {
    group = "build"
    description = "Compile protocol"
    source = fileTree(file("../protocol")) {
        include("**/*.java")
    }
    classpath = files(androidComponents.sdkComponents.bootClasspath) + protocolCompileOnly
    destinationDirectory.set(layout.buildDirectory.dir("protocol-classes"))
    sourceCompatibility = JavaVersion.VERSION_17.toString()
    targetCompatibility = JavaVersion.VERSION_17.toString()
    options.encoding = "UTF-8"
}

val packageProtocolJar = tasks.register<Jar>("packageProtocolJar") {
    group = "build"
    description = "Package protocol"
    from(compileProtocol.map { it.destinationDirectory })
    archiveFileName.set("rebuttal-protocol.jar")
    destinationDirectory.set(layout.buildDirectory.dir("protocol-libs"))
}

tasks.named("preBuild") {
    dependsOn(packageProtocolJar)
}

dependencies {
    protocolCompileOnly(libs.jspecify)
    implementation(files(packageProtocolJar.flatMap { it.archiveFile }))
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
    implementation(libs.androidx.emoji2.emojipicker)
    implementation(libs.material)
    implementation(libs.touchimageview)
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)
    implementation(libs.androidx.car.app.automotive)
    implementation(libs.jspecify)
    testImplementation(libs.junit)
    testImplementation(libs.mockito.core)
    testImplementation(libs.json)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
    annotationProcessor(libs.compiler)
}
