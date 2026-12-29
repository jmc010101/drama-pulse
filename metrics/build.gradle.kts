import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

fun loadAppConfig(): Properties {
    val configFile = rootProject.file("config/app.properties")
    check(configFile.isFile) { "Missing app config: ${configFile.path}" }
    return Properties().apply {
        configFile.inputStream().use { load(it) }
    }
}

fun Properties.optionalValue(channel: String, key: String): String? =
    getProperty("$channel.$key")?.trim()?.takeIf { it.isNotEmpty() }
        ?: getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }

fun Properties.requiredValue(channel: String, key: String): String =
    optionalValue(channel, key)
        ?: error("Missing '$channel.$key' or '$key' in config/app.properties")

fun String.asBuildConfigString(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val appConfig = loadAppConfig()

android {
    namespace = "net.corekit.metrics"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    flavorDimensions += "channel"
    productFlavors {
        create("dev") {
            dimension = "channel"
            addAnalyticsBuildConfigFields("dev")
        }
        create("prod") {
            dimension = "channel"
            addAnalyticsBuildConfigFields("prod")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly(libs.remax.core)
    compileOnly(platform(libs.firebase.bom))
    compileOnly(libs.firebase.analytics)

    api("com.adjust.sdk:adjust-android:5.4.3")
    api("com.android.installreferrer:installreferrer:2.2")
    api("com.google.android.gms:play-services-ads-identifier:18.2.0")
    api("cn.thinkingdata.android:ThinkingAnalyticsSDK:3.2.3")

    implementation("com.google.code.gson:gson:2.11.0")
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}

fun com.android.build.api.dsl.ProductFlavor.addAnalyticsBuildConfigFields(channel: String) {
    buildConfigField("String", "ADJUST_APP_TOKEN", appConfig.requiredValue(channel, "adjustAppToken").asBuildConfigString())
    buildConfigField("String", "THINKING_DATA_APP_ID", appConfig.requiredValue(channel, "thinkingDataAppId").asBuildConfigString())
    buildConfigField("String", "THINKING_DATA_SERVER_URL", appConfig.requiredValue(channel, "thinkingDataServerUrl").asBuildConfigString())
}
