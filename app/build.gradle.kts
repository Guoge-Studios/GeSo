plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.guogestudios.geso"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.guogestudios.geso"
        minSdk = 26
        targetSdk = 36
        versionName = providers.gradleProperty("geso.versionName").get()
        versionCode = providers.gradleProperty("geso.versionCode").get().toInt()
    }

    val releaseKeystore = providers.environmentVariable("GESO_KEYSTORE_FILE").orNull
    if (releaseKeystore != null) {
        signingConfigs.create("distribution") {
            storeFile = file(releaseKeystore)
            storePassword = providers.environmentVariable("GESO_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("GESO_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("GESO_KEY_PASSWORD").get()
        }
    }
    buildTypes.named("release") {
        signingConfig = signingConfigs.findByName("distribution")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("org.apache.commons:commons-csv:1.14.1")
    testImplementation("junit:junit:4.13.2")
}
