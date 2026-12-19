import java.util.Properties

plugins {
    id("com.android.application") version "9.1.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21"
}
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val visitServer = providers.gradleProperty("visitServer")
    .getOrElse(localProperties.getProperty("visitServer", ""))
    .trim().trimEnd('/')

android {
    namespace = "roundbook.visits"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
    }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        debug { manifestPlaceholders["cleartext"] = "true" }
        release { manifestPlaceholders["cleartext"] = "false" }
    }
    defaultConfig.buildConfigField("String", "SERVER", "\"$visitServer\"")
}
dependencies {
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3-android:1.4.0")
    implementation("androidx.work:work-runtime:2.10.5")
    testImplementation("junit:junit:4.13.2")
}
