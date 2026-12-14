import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// The Maps key stays out of source control: local.properties, or the MAPS_API_KEY env var on CI.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val mapsApiKey: String = localProperties.getProperty("MAPS_API_KEY")
    ?: System.getenv("MAPS_API_KEY")
    ?: ""

// Release signing comes from the environment so no keystore or password is committed.
val releaseKeystore: String? = System.getenv("CURBSPOT_KEYSTORE")?.takeIf { it.isNotBlank() }

// Version numbers live in version.properties; push.bat raises the build number.
val versionProperties = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}

android {
    namespace = "com.curbspot.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.curbspot.app"
        minSdk = 26
        targetSdk = 36
        versionCode = versionProperties.getProperty("VERSION_CODE").trim().toInt()
        versionName = versionProperties.getProperty("VERSION_NAME").trim()
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
        buildConfigField("boolean", "HAS_MAPS_KEY", mapsApiKey.isNotBlank().toString())
        // Optional: snow and emergency street-cleaning suspensions from NYC 311.
        val key311 = localProperties.getProperty("NYC_311_API_KEY") ?: System.getenv("NYC_311_API_KEY") ?: ""
        buildConfigField("String", "NYC_311_API_KEY", "\"${key311.trim()}\"")
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("CURBSPOT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CURBSPOT_KEY_ALIAS")
                keyPassword = System.getenv("CURBSPOT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.work.runtime)
    implementation(libs.datastore)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)

    implementation(libs.play.maps)
    implementation(libs.play.location)
    implementation(libs.maps.compose)

    testImplementation(libs.junit)
}
