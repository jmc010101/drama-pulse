pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // These artifacts are hosted by Chartboost; do not query third-party mirrors for them.
        exclusiveContent {
            forRepositories(
                maven {
                    name = "ChartboostAds"
                    url = uri("https://cboost.jfrog.io/artifactory/chartboost-ads/")
                },
                maven {
                    name = "ChartboostMediation"
                    url = uri("https://cboost.jfrog.io/artifactory/chartboost-mediation/")
                },
                maven {
                    name = "ChartboostCore"
                    url = uri("https://cboost.jfrog.io/artifactory/chartboost-core/")
                },
            )
            filter {
                includeGroup("com.chartboost")
                includeModule("com.iab.omid.library", "chartboost-omsdk-android")
            }
        }

        maven {
            setUrl("https://artifact.bytedance.com/repository/pangle")
        }
        maven {
            setUrl("https://dl-maven-android.mintegral.com/repository/mbridge_android_sdk_oversea")
        }
        maven {
            setUrl("https://jfrog.anythinktech.com/artifactory/overseas_sdk")
        }
        maven {
            setUrl("https://android-sdk.is.com/")
        }
        maven("https://jitpack.io")
        maven {
            url = uri("https://maven.app-plat.com/repository/maven-public")
            credentials {
                username = "touka"
                password = "_vLA11XBcLwJ8L1JX5m3DKTH"
            }
        }
        maven("https://maven.aliyun.com/nexus/content/groups/public/")
        maven("https://maven.aliyun.com/nexus/content/repositories/jcenter")
        maven("https://maven.aliyun.com/nexus/content/repositories/google")
        maven("https://maven.aliyun.com/nexus/content/repositories/gradle-plugin")
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/toukaRemax/remax_sdk")
            val localProperties = java.util.Properties()
            val localPropertiesFile = rootDir.resolve("local.properties")
            if (localPropertiesFile.exists()) {
                localPropertiesFile.inputStream().use(localProperties::load)
            }
            val remaxSdkPassword = providers.environmentVariable("REMAX_SDK_TOKEN")
                .orElse(providers.provider { localProperties.getProperty("REMAX_SDK_TOKEN") ?: "" })
                .get()
            credentials {
                username = "toukaRemax"
                password = remaxSdkPassword
            }
        }
    }
}

rootProject.name = "drama-pulse"
include(":app")
include(":metrics")
include(":push")

// 默认使用发布包；仅在显式指定 -PremaxSdkLocalPath 时联调 SDK 源码。
providers.gradleProperty("remaxSdkLocalPath").orNull?.let { sdkPath ->
    val sdkDir = file(sdkPath)
    check(sdkDir.isDirectory) { "Missing local ReMax SDK: $sdkDir" }
    includeBuild(sdkDir) {
        dependencySubstitution {
            substitute(module("com.github.toukaremax:core")).using(project(":core"))
            substitute(module("com.github.toukaremax:bill")).using(project(":bill"))
        }
    }
}
