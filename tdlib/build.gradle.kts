// TDLib (official Telegram library): Java sources and native libtdjni.so produced by scripts/build-tdlib.sh.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "org.drinkless.tdlib"
    compileSdk = 37
    compileSdkMinor = 1
    defaultConfig {
        minSdk = 33
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // TdApi.java uses @IntDef and @Nullable.
    api(libs.androidx.annotation)
}
