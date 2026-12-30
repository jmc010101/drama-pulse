# DramaPulse

DramaPulse 是一个 Android 原生多模块项目，使用 Kotlin、Jetpack Compose 和 Gradle。

- `app`：Android 应用，包含 `dev` 和 `prod` 两个渠道。
- `push`：通知、常驻播放和推送相关能力。
- `metrics`：广告、归因和统计能力。

开发包沿用 `com.leafmotivation.quizguessoncolor`，正式包、提现和 FCM 上报使用 `com.dramapulse.app.miniseries`。

## 环境要求

- Android Studio 可在 macOS、Linux 或 Windows 上使用。下文的 `.sh` 示例需要 Bash，Windows 可用 Android Studio 或 `gradlew.bat` 执行 Gradle 构建。
- 本地开发脚本使用 JDK 17 或更高版本，可以使用 Android Studio 自带的 JBR。项目的 Gradle 构建进程使用 JDK 25，缺少时 Gradle 会尝试下载。
- Android SDK Platform 36、Build Tools 36.0.0 和 Platform Tools。
- 可访问 Google Maven、Maven Central、JitPack 和项目声明的广告 SDK 仓库。
- [ReMax Next-Gen 1.0.1-rc01](doc/remax-1.0.1-rc01.md) 通过 GitLab Maven 免令牌拉取。渠道、埋点和收益分发仍依赖 GitHub Packages 的 Core 1.0.15，使用其发布包需要只读令牌。
- 安装和运行需要 Android 8.0（API 26）或更高版本。可使用模拟器或已开启 USB 调试的真机。

## 首次配置

本地构建和 CI 都从检出的代码读取以下配置。

- `config/app.properties` 保存 `dev` 和 `prod` 渠道的应用配置。
- `app/src/dev/google-services.json` 和 `app/src/prod/google-services.json` 分别提供两个渠道的 Firebase 配置。正式渠道文件需要为新包名单独提供。

在项目根目录的 `local.properties` 中配置 Android SDK 路径。使用 Core 发布包时，在同一文件填入只读令牌。

```properties
sdk.dir=/path/to/Android/sdk
REMAX_SDK_TOKEN=你的_GitHub_Packages_只读令牌
```

`REMAX_SDK_TOKEN` 也可以通过同名环境变量提供，环境变量优先级更高。只授予读取私有包所需的最小权限，不要把它写进源码或提交记录。

如果已有源码，可以用 Gradle 分别替换 Core 或 Next-Gen，也可同时指定两个路径。`check-env.sh`、`run-dev.sh` 和 `启动开发版.command` 仍会检查 `REMAX_SDK_TOKEN`。

```bash
./gradlew :app:assembleDevDebug -PremaxSdkLocalPath=/path/to/remax_sdk
./gradlew :app:assembleDevDebug -PremaxNextGenLocalPath=/path/to/remax-next-gen-sdk
```

## 本地运行

先检查环境：

```bash
./scripts/check-env.sh
```

构建、安装并启动 `devDebug`。

```bash
./scripts/run-dev.sh
```

也可以直接在访达双击项目根目录的 `启动开发版.command`，自动构建、安装并启动应用。

只有一个在线设备时，脚本会自动选中。多个设备在线时，用 `ANDROID_SERIAL=emulator-5554 ./scripts/run-dev.sh` 指定目标。没有在线设备时，脚本会自动启动唯一的 AVD。若有多个 AVD，用 `ANDROID_AVD_NAME=你的AVD名称 ./scripts/run-dev.sh` 指定要启动的模拟器。

APK 包含 `armeabi-v7a` 和 `arm64-v8a` 原生库，使用模拟器时请选择 ARM64 AVD。脚本根据构建元数据安装当前 APK，更新安装会保留应用数据。签名冲突或版本降级时，脚本会报错并停止。

只构建 APK：

```bash
./scripts/run-dev.sh build
```

APK 位于 `app/build/outputs/apk/dev/debug/`。也可以在 Android Studio 中选择 `app` 的 `devDebug` 构建变体后点击 Run。

## 本地构建正式 APK

```bash
./gradlew :app:verifyProdSigning
./scripts/check-env.sh --prod
./gradlew :app:assembleProdRelease
```

APK 位于 `app/build/outputs/apk/prod/release/`。

## GitHub Actions 正式包构建

在 GitHub 仓库打开 **Actions → Android CI → Run workflow**，选择要构建的分支并运行。工作流仅支持手动触发，执行 `prod-aab` 任务。同一时间只运行一个正式包构建，正在运行的任务会继续执行。

1. 检出所选分支，在 Ubuntu runner 上配置 Temurin JDK 17 和 Gradle 缓存。Gradle 构建进程使用项目指定的 JDK 25。
2. 从仓库读取构建所需的应用配置和正式渠道 Firebase 配置。ReMax SDK 令牌优先使用 `REMAX_SDK_TOKEN` Secret，也可以从 `DRAMA_PULSE_SECRETS` JSON 的 `remax_sdk_token` 字段读取。两个来源都为空时，任务失败。
3. 按下方顺序准备正式签名。`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS` 和 `ANDROID_KEY_PASSWORD` 三个 Secret 分别优先于 `config/app.properties` 中的 `prod.signingStorePassword`、`prod.signingKeyAlias` 和 `prod.signingKeyPassword`。已有签名库需要提供匹配的别名，新建签名库时如未指定别名则随机生成，私钥密码默认与签名库密码相同。
4. 执行 `./gradlew :app:bundleProdRelease :app:assembleProdRelease`，同时构建正式 AAB 和 APK。Gradle 会先校验签名库、私钥和证书，任何一项校验失败都会中止构建。CI 最多使用两个 Gradle worker，每 30 秒记录一次内存用量，并在任务结束前检查系统是否留下内存不足的记录。
5. 构建成功后，在该次运行的 **Summary → Artifacts** 下载产物。正式 AAB 由此下载后手动发布。

### CI 签名文件选取顺序

1. 如果检出的分支包含 `app/src/prod/release/prod-release.jks`，直接使用这个文件。
2. 如果分支里没有 JKS，且配置了 `ANDROID_KEYSTORE_BASE64` Secret，将其解码到 runner 的临时目录。使用已有 JKS 时，需要提供与它匹配的签名凭据。
3. 如果两处都没有 JKS，CI 会生成新 JKS。若未提供签名库密码，CI 会生成随机密码。生成后先将 JKS 提交并推回本次运行的分支，再开始构建。这个分支必须允许工作流推送。若推送成功但后续步骤失败，JKS 会留在分支上，密码文件可能未上传。

### 构建产物

CI 上传的 APK 和 AAB 使用相同的文件名主体，例如 `DramaPulse-1.0.3-build4-a3f9c2-ProdRelease.apk` 和 `DramaPulse-1.0.3-build4-a3f9c2-ProdRelease.aab`。其中 `1.0.3` 和 `4` 分别来自 Gradle 的 `versionName` 和 `versionCode`，每次构建生成一个新的 6 位十六进制随机串，两个文件共用。本地构建的文件名不变。

| Artifact | 内容 |
| --- | --- |
| `prod-release-aab` | 已签名的 Android App Bundle，来自 `app/build/outputs/bundle/prodRelease/` |
| `prod-release-apk` | 已签名的 Android APK，来自 `app/build/outputs/apk/prod/release/` |
| `prod-release-mapping` | R8 混淆映射，来自 `app/build/outputs/mapping/prodRelease/mapping.txt`，缺失时上传步骤会报错 |
| `prod-generated-keystore` | 当次运行新生成的 JKS，保留 1 天 |
| `prod-signing-info` | 当次生成 JKS 的别名和明文密码，保留 1 天 |

后两项仅在当次运行生成新 JKS 且流程执行到上传步骤时出现。有仓库读取权限的人可以下载这些产物，提交到分支的 JKS 会留在 Git 历史中。

## 本地验证

构建开发 APK，并运行 `app` 和 `push` 模块的单元测试。

```bash
./scripts/run-dev.sh build
./gradlew :app:testDevDebugUnitTest :push:testDebugUnitTest
```

