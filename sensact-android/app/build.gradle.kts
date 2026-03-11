import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun quoted(value: String): String = "\"$value\""

val supabaseUrl = providers.gradleProperty("SENSACT_SUPABASE_URL")
    .orElse("https://helavgrvwipmdvyejfom.supabase.co")
    .get()
val supabaseAnonKey = providers.gradleProperty("SENSACT_SUPABASE_ANON_KEY")
    .orElse("sb_publishable_KbEcBIXJV2oJerpcSdL8Xg_ec10R9p-")
    .get()
val googleWebClientId = providers.gradleProperty("SENSACT_GOOGLE_WEB_CLIENT_ID")
    .orElse("287321227738-48ae3oc2b2g8ear0uj76lb8o49hqqjf5.apps.googleusercontent.com")
    .get()

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
val hasKeystoreProperties = keystorePropertiesFile.exists().also { exists ->
    if (exists) {
        keystorePropertiesFile.inputStream().use(keystoreProperties::load)
    }
}
fun hasSigningProperties(vararg names: String): Boolean = hasKeystoreProperties &&
    names.all { !keystoreProperties.getProperty(it).isNullOrBlank() }

val hasDebugKeystore = hasSigningProperties(
    "debugStoreFile",
    "debugStorePassword",
    "debugKeyAlias",
    "debugKeyPassword",
)
val hasReleaseKeystore = hasSigningProperties(
    "storeFile",
    "storePassword",
    "keyAlias",
    "keyPassword",
)

android {
    namespace = "com.lingyun.app.sensact"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.lingyun.app.sensact"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SUPABASE_URL", quoted(supabaseUrl))
        buildConfigField("String", "SUPABASE_ANON_KEY", quoted(supabaseAnonKey))
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", quoted(googleWebClientId))
        buildConfigField("long", "HEARTBEAT_INTERVAL_MS", "60000L")
        buildConfigField("String", "IMAGE_ARTIFACT_BUCKET", quoted("sensact-images"))
    }

    signingConfigs {
        if (hasDebugKeystore) {
            create("projectDebug") {
                storeFile = rootProject.file(keystoreProperties.getProperty("debugStoreFile"))
                storePassword = keystoreProperties.getProperty("debugStorePassword")
                keyAlias = keystoreProperties.getProperty("debugKeyAlias")
                keyPassword = keystoreProperties.getProperty("debugKeyPassword")
            }
        }
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            if (hasDebugKeystore) {
                signingConfig = signingConfigs.getByName("projectDebug")
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":runtime:core"))
    implementation(project(":runtime:data"))
    implementation(project(":runtime:capability"))
    implementation(project(":runtime:diagnostics"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.googleid)

    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)
    implementation(libs.koin.androidx.compose.navigation)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
