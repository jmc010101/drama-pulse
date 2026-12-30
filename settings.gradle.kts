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
        exclusiveContent {
            forRepository {
                maven("https://gitlab.corp.touka.plus/api/v4/projects/585/packages/maven") {
                    name = "ReMaxNextGen"
                }
            }
            filter { includeGroup("com.remax") }
        }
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
            content { includeModule("com.github.toukaremax", "core") }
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

// 原有本地路径仍用于独立的 Core（渠道、埋点与收益分发）。
providers.gradleProperty("remaxSdkLocalPath").orNull?.let { sdkPath ->
    val sdkDir = file(sdkPath)
    check(sdkDir.isDirectory) { "Missing local ReMax SDK: $sdkDir" }
    includeBuild(sdkDir) {
        dependencySubstitution {
            substitute(module("com.github.toukaremax:core")).using(project(":core"))
        }
    }
}

// Next-Gen 与旧 Core 是独立仓库，允许单独替换或同时联调。
providers.gradleProperty("remaxNextGenLocalPath").orNull?.let { sdkPath ->
    val sdkDir = file(sdkPath)
    check(sdkDir.resolve("ads-core").isDirectory) { "Missing ReMax Next-Gen SDK: $sdkDir" }
    includeBuild(sdkDir) {
        dependencySubstitution {
            listOf(
                "ads-core", "config-remote", "remax-ump", "google-common",
                "adapter-admob", "adapter-gam", "adapter-pangle", "adapter-topon",
            ).forEach { name ->
                substitute(module("com.remax:$name")).using(project(":$name"))
            }
        }
    }
}
