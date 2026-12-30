import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Same test key on every build, so updates install over the old app.
// For testing only: use a new private key before publishing.
val testKey = layout.buildDirectory.file("test.p12").get().asFile
testKey.parentFile.mkdirs()
testKey.writeBytes(Base64.getMimeDecoder().decode(rootProject.file("debug.keystore.b64").readText()))

android {
    namespace = "com.j3r3my.studio"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.j3r3my.studio"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = testKey
            storeType = "pkcs12"
            storePassword = "android"
            keyAlias = "test"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
}
