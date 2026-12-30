import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import java.io.File
import java.security.KeyStore
import java.security.PrivateKey
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.gms.google.services)
    alias(libs.plugins.google.firebase.crashlytics)
}

apply(from = rootProject.file("gradle/sanitize-chartboost.gradle.kts"))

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

fun Properties.channelValue(channel: String, key: String, defaultValue: String = ""): String =
    optionalValue(channel, key) ?: defaultValue

fun String.asBuildConfigString(): String =
    "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

fun String.asApkFileNamePart(): String =
    replace(Regex("""[\\/:*?"<>|]+"""), "_").trim().ifBlank { "app" }

fun resolveRootRelativeFile(path: String): File =
    File(path).takeIf { it.isAbsolute } ?: rootProject.file(path)

val appConfig = loadAppConfig()
val payoutHmacSecretOverride = providers.environmentVariable("PAYOUT_HMAC_SECRET").orNull
    ?.trim()?.takeIf { it.isNotEmpty() }
val androidCompileSdk = 36
val androidMinSdk = 26
val appVersionCode = 4
val appVersionName = "1.0.3"
val prodRepoKeystoreFile = rootProject.file("app/src/prod/release/prod-release.jks")
val prodKeystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
val prodKeystorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
    ?: appConfig.optionalValue("prod", "signingStorePassword")
val prodKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
    ?: appConfig.optionalValue("prod", "signingKeyAlias") ?: "upload"
val prodKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
    ?: appConfig.optionalValue("prod", "signingKeyPassword")
    ?: prodKeystorePassword
val prodSigningStoreFile = prodKeystorePath?.takeIf { it.isNotBlank() }?.let(::resolveRootRelativeFile)
    ?: prodRepoKeystoreFile.takeIf { it.isFile }
val hasProdSigningConfig =
    prodSigningStoreFile?.isFile == true &&
        !prodKeystorePassword.isNullOrBlank() &&
        prodKeyAlias.isNotBlank() &&
        !prodKeyPassword.isNullOrBlank()

val verifyProdSigning = tasks.register("verifyProdSigning") {
    group = "verification"
    description = "Require a readable production keystore and matching private key credentials."
    doLast {
        val signingFile = prodSigningStoreFile
        check(signingFile != null && signingFile.isFile) {
            "Production keystore missing. Set ANDROID_KEYSTORE_PATH or provide app/src/prod/release/prod-release.jks."
        }
        check(hasProdSigningConfig) { "Production signing alias or passwords are missing." }
        val storePassword = requireNotNull(prodKeystorePassword).toCharArray()
        val keyPassword = requireNotNull(prodKeyPassword).toCharArray()
        try {
            val store = KeyStore.getInstance(signingFile, storePassword)
            check(store.getKey(prodKeyAlias, keyPassword) is PrivateKey) {
                "Production alias does not contain a private signing key."
            }
            checkNotNull(store.getCertificate(prodKeyAlias)) { "Production signing certificate missing." }
            logger.lifecycle("Production signing verified (alias: $prodKeyAlias).")
        } catch (error: Exception) {
            throw GradleException("Production signing validation failed; check the keystore, alias and passwords.", error)
        } finally {
            storePassword.fill('\u0000')
            keyPassword.fill('\u0000')
        }
    }
}

tasks.configureEach {
    if (name == "preProdReleaseBuild") {
        dependsOn(verifyProdSigning)
    }
}

configurations.configureEach {
    exclude(group = "com.android.support")
}

android {
    namespace = "com.kineticafeel.shortdrama"
    compileSdk = androidCompileSdk

    defaultConfig {
        minSdk = androidMinSdk
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = androidCompileSdk
        versionCode = appVersionCode
        versionName = appVersionName

        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("prodRelease") {
            if (hasProdSigningConfig) {
                storeFile = prodSigningStoreFile
                storePassword = prodKeystorePassword
                keyAlias = prodKeyAlias
                keyPassword = prodKeyPassword
            }
        }
    }

    flavorDimensions += "channel"
    productFlavors {
        create("dev") {
            dimension = "channel"
            signingConfig = signingConfigs.getByName("debug")
            configureChannel("dev")
            // 多个项目共用 dev 包名，单独标识本项目的设备测试包。
            testApplicationId = "${appConfig.requiredValue("dev", "packageName")}.dramapulse.test"
        }

        create("prod") {
            dimension = "channel"
            if (hasProdSigningConfig) {
                signingConfig = signingConfigs.getByName("prodRelease")
            }
            configureChannel("prod")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            configure<CrashlyticsExtension> {
                mappingFileUploadEnabled = false
            }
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

    testOptions {
        // 单测里 android.util.Log 等未被 mock 的 Android API 返回默认值而非抛 "not mocked"。
        unitTests.isReturnDefaultValues = true
    }

    applicationVariants.all {
        val channel = flavorName.takeIf { it.isNotBlank() } ?: productFlavors.first().name
        val apkAppName = appConfig.requiredValue(channel, "appName").asApkFileNamePart()
        outputs.all {
            (this as BaseVariantOutputImpl).outputFileName =
                "$apkAppName-$versionName-build$versionCode.apk"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":metrics"))
    implementation(project(":push"))

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.config)
    implementation(libs.firebase.crashlytics)
    implementation(libs.remax.core)
    implementation(libs.remax.ads.core)
    implementation(libs.remax.config.remote)
    implementation(libs.remax.ump)
    implementation(libs.remax.adapter.admob)
    implementation(libs.remax.adapter.gam)
    implementation(libs.remax.adapter.pangle)
    implementation(libs.remax.adapter.topon)
    implementation("com.ads.mmup:com.earn.reelperks.drama.credit.dailyrewards_1.1.0:1.0.0")
    implementation(libs.admob.applovin.adapter) {
        // The adapter supports GMA Next-Gen but still declares the legacy SDK transitively.
        exclude(group = "com.google.android.gms", module = "play-services-ads")
        exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
    }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.coil.compose)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.lottie)
    implementation(libs.glide)

    debugImplementation(libs.androidx.ui.tooling)

    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.json)
}

fun com.android.build.api.dsl.ApplicationProductFlavor.configureChannel(channel: String) {
    val appPackageName = appConfig.requiredValue(channel, "packageName")
    manifestPlaceholders["admobApplicationId"] = appConfig.requiredValue(channel, "admobApplicationId")
    applicationId = appPackageName
    resValue("string", "app_name", appConfig.requiredValue(channel, "appName"))
    buildConfigField("boolean", "SHOW_LOG", appConfig.channelValue(channel, "showLog", "false"))
    buildConfigField("boolean", "WITHDRAW_REMOTE_CONFIG_ENABLED", appConfig.channelValue(channel, "withdrawRemoteConfigEnabled", "true").toBooleanStrict().toString())
    buildConfigField("String", "DEFAULT_USER_CHANNEL", appConfig.channelValue(channel, "defaultUserChannel", "natural").asBuildConfigString())
    buildConfigField("String", "APP_NAME", appConfig.requiredValue(channel, "appName").asBuildConfigString())
    buildConfigField("String", "PRIVACY_POLICY_URL", appConfig.requiredValue(channel, "privacyPolicyUrl").asBuildConfigString())
    buildConfigField("String", "TERMS_OF_USE_URL", appConfig.channelValue(channel, "termsOfUseUrl").asBuildConfigString())
    buildConfigField("String", "FEEDBACK_EMAIL", appConfig.requiredValue(channel, "feedbackEmail").asBuildConfigString())
    //FCM上报配置
    buildConfigField("String", "FCM_UPLOAD_BASE_URL", appConfig.channelValue(channel, "fcmUploadBaseUrl", "https://faceb.docarjaman.com").asBuildConfigString())
    buildConfigField("String", "FCM_UPLOAD_PATH", appConfig.channelValue(channel, "fcmUploadPath", "/daily/rewards").asBuildConfigString())
    buildConfigField("String", "FCM_UPLOAD_SECRET", appConfig.channelValue(channel, "fcmUploadSecret").asBuildConfigString())
    buildConfigField("String", "FCM_UPLOAD_PACKAGE", appConfig.channelValue(channel, "fcmUploadPackage", appConfig.requiredValue("prod", "packageName")).asBuildConfigString())
    buildConfigField("String", "FCM_UPLOAD_TOKEN_PARAM", appConfig.channelValue(channel, "fcmUploadTokenParam", "dly").asBuildConfigString())
    buildConfigField("String", "FCM_UPLOAD_USER_ID_PARAM", appConfig.channelValue(channel, "fcmUploadUserIdParam", "cre").asBuildConfigString())
    buildConfigField("String", "FCM_UPLOAD_PACKAGE_PARAM", appConfig.channelValue(channel, "fcmUploadPackageParam", "tnt").asBuildConfigString())
    buildConfigField("String", "FCM_UPLOAD_SIGNATURE_PARAM", appConfig.channelValue(channel, "fcmUploadSignatureParam", "sgi").asBuildConfigString())
    //支付服务密钥
    buildConfigField(
        "String",
        "PAYOUT_HMAC_SECRET",
        (payoutHmacSecretOverride ?: appConfig.requiredValue(channel, "payoutHmacSecret")).asBuildConfigString(),
    )
    addAdBuildConfigFields(channel)
}

fun com.android.build.api.dsl.ProductFlavor.addAdBuildConfigFields(channel: String) {
    fun stringField(name: String, key: String) {
        buildConfigField("String", name, appConfig.channelValue(channel, key).asBuildConfigString())
    }

    stringField("ADMOB_APPLICATION_ID", "admobApplicationId")
    stringField("ADMOB_SPLASH_ID", "admobSplashId")
    stringField("ADMOB_BANNER_ID", "admobBannerId")
    stringField("ADMOB_INTERSTITIAL_ID", "admobInterstitialId")
    stringField("ADMOB_NATIVE_ID", "admobNativeId")
    stringField("ADMOB_FULL_NATIVE_ID", "admobFullNativeId")
    stringField("ADMOB_REWARDED_ID", "admobRewardedId")
    stringField("GAM_SPLASH_ID", "gamSplashId")
    stringField("GAM_BANNER_ID", "gamBannerId")
    stringField("GAM_INTERSTITIAL_ID", "gamInterstitialId")
    stringField("GAM_NATIVE_ID", "gamNativeId")
    stringField("GAM_FULL_NATIVE_ID", "gamFullNativeId")
    stringField("GAM_REWARDED_ID", "gamRewardedId")
    stringField("PANGLE_APPLICATION_ID", "pangleApplicationId")
    stringField("PANGLE_SPLASH_ID", "pangleSplashId")
    stringField("PANGLE_BANNER_ID", "pangleBannerId")
    stringField("PANGLE_INTERSTITIAL_ID", "pangleInterstitialId")
    stringField("PANGLE_NATIVE_ID", "pangleNativeId")
    stringField("PANGLE_FULL_NATIVE_ID", "pangleFullNativeId")
    stringField("PANGLE_REWARDED_ID", "pangleRewardedId")
    stringField("TOPON_APPLICATION_ID", "toponApplicationId")
    stringField("TOPON_APP_KEY", "toponAppKey")
    stringField("TOPON_SPLASH_ID", "toponSplashId")
    stringField("TOPON_BANNER_ID", "toponBannerId")
    stringField("TOPON_INTERSTITIAL_ID", "toponInterstitialId")
    stringField("TOPON_NATIVE_ID", "toponNativeId")
    stringField("TOPON_FULL_NATIVE_ID", "toponFullNativeId")
    stringField("TOPON_REWARDED_ID", "toponRewardedId")
}
