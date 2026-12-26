import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Optional: api_id / api_hash in local.properties only pre-fill the first-run form (the user enters their own keys).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) f.inputStream().use(::load)
}
// `-PemptyApiForm` builds an APK for other people: no keys inside, the form starts empty.
val emptyApiForm = providers.gradleProperty("emptyApiForm").isPresent
val tgApiId = (if (emptyApiForm) "" else localProps.getProperty("TG_API_ID").orEmpty()).ifBlank { "0" }
val tgApiHash = if (emptyApiForm) "" else localProps.getProperty("TG_API_HASH").orEmpty()

android {
    namespace = "de.danil.zenchat"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "de.danil.zenchat"
        minSdk = 33
        targetSdk = 37
        versionCode = 13
        versionName = "0.2.11"
        ndk { abiFilters += "arm64-v8a" }
        buildConfigField("int", "TG_API_ID", tgApiId)
        buildConfigField("String", "TG_API_HASH", "\"$tgApiHash\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Release key: local.properties (not in git) or environment variables (GitHub Actions secrets). Without one the
    // release is signed with the debug key, so it still installs (but can't update an APK signed with the real key).
    fun signing(name: String): String? = localProps.getProperty(name) ?: System.getenv(name)?.takeIf { it.isNotBlank() }
    val storeFile = signing("RELEASE_STORE_FILE")
    if (storeFile != null) signingConfigs.create("release") {
        this.storeFile = file(storeFile)
        storePassword = signing("RELEASE_STORE_PASSWORD")
        keyAlias = signing("RELEASE_KEY_ALIAS")
        keyPassword = signing("RELEASE_KEY_PASSWORD")
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(project(":tdlib"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.coil.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.lottie.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
