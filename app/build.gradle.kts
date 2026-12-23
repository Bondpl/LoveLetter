import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    id("com.google.gms.google-services")
}

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use { load(it) }
    }
}

val serverUrl = localProperties.getProperty("MY_EU_SERVER_URL") ?: "https://api.your-domain.com"
val admobAppId = localProperties.getProperty("ADMOB_APP_ID")
    ?: "ca-app-pub-3940256099942544~3347511713" // Google sample app ID, real one goes in local.properties
val admobRewardedAdUnitIdDebug = localProperties.getProperty("ADMOB_REWARDED_AD_UNIT_ID_DEBUG")
    ?: "ca-app-pub-3940256099942544/5224354917"
val admobRewardedAdUnitIdRelease = localProperties.getProperty("ADMOB_REWARDED_AD_UNIT_ID")
    ?: "ca-app-pub-3940256099942544/5224354917" // Google test unit, real one goes in local.properties
val proProductId = localProperties.getProperty("GOOGLE_PLAY_PRO_PRODUCT_ID")
    ?: "loveletter_pro_lifetime"

android {
    namespace = "com.bond.loveletter"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.bond.loveletter"
        minSdk = 28
        targetSdk = 36
        versionCode = 4
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")
        buildConfigField("String", "PRO_PRODUCT_ID", "\"$proProductId\"")
        manifestPlaceholders["ADMOB_APP_ID"] = admobAppId
    }

    // Upload key for Google Play. Values come from the git-ignored local.properties
    val uploadStoreFile = localProperties.getProperty("UPLOAD_STORE_FILE")
    signingConfigs {
        if (uploadStoreFile != null) {
            create("upload") {
                storeFile = file(uploadStoreFile)
                storePassword = localProperties.getProperty("UPLOAD_STORE_PASSWORD")
                keyAlias = localProperties.getProperty("UPLOAD_KEY_ALIAS")
                keyPassword = localProperties.getProperty("UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"$admobRewardedAdUnitIdDebug\"")
        }
        getByName("release") {
            buildConfigField("String", "ADMOB_REWARDED_AD_UNIT_ID", "\"$admobRewardedAdUnitIdRelease\"")
            // R8 on; proguard-rules.pro keeps constructors of classes created by reflection
            // (Room, WorkManager). Verify with the releaseTest variant after changing it.
            optimization {
                enable = true
                keepRules {
                    files.add(file("proguard-rules.pro"))
                }
            }
            signingConfigs.findByName("upload")?.let { signingConfig = it }
        }
        // Local-only variant to try R8 on an emulator/phone. Same package (Firebase needs it),
        // signed with the debug key, never uploaded to Play.
        create("releaseTest") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            optimization {
                enable = true
                keepRules {
                    files.add(file("proguard-rules.pro"))
                }
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.ui)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.okhttp)
    implementation(platform("com.google.firebase:firebase-bom:34.14.1"))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.play.services.ads)
    implementation(libs.billing.ktx)
    implementation(libs.user.messaging.platform)
}
