plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp") version "2.0.21-1.0.27"
}

android {
    namespace = "com.custom.coloros17.fluidhook"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.custom.coloros17.fluidhook"
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "1.2.1"
    }

    buildFeatures {
        buildConfig = true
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
    compileOnly("de.robv.android.xposed:api:82")
    implementation("com.highcapable.yukihookapi:api:1.2.1")
    ksp("com.highcapable.yukihookapi:ksp-xposed:1.2.1")
    implementation("androidx.annotation:annotation:1.8.2")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
}
