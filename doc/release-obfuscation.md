# Release 混淆核查

## ReMax Next-Gen 1.0.1-rc01

2026-12-30，使用 Maven 发布包执行 `./gradlew :app:assembleDevRelease` 并在 SM-A566B 验证。下方旧版 Bill 的核查记录仅供历史对照。接入和对账方法见 [ReMax 接入说明](remax-1.0.1-rc01.md)。

- SDK 通过 Manifest 类名和无参构造发现适配器。`ads-core` 及各适配器的 consumer rules 已保留实现类和构造函数。APK Manifest 与 `app/build/outputs/mapping/devRelease/mapping.txt` 中的 `AdMobAdapter`、`GamAdapter`、`PangleAdapter` 和 `TopOnAdapter` 均一致。没有新增全局 keep 或忽略警告的规则。
- 真机冷启动时 `config_init_end` 返回 `ready`，四个顶层适配器均发出 `adapter_init_ready`。本次无缓存，在线配置在约 30 秒内未就绪，`config_background_end` 返回 `ready_with_fallback`，跳过开屏并进入首页。此项验证覆盖反射发现与初始化，未验证真实广告填充或服务端收款。
- R8 仍提示 TikTok 引用 BillingClient、Pangle 引用部分内部类型与 Five、快手引用数据采集控制器、gRPC 引用旧 OkHttp 和 JNDI 时缺类。MMUP 还有 stack map 警告。涉及这些下游路径时需另做实测。

## 历史核查

2026-09-11：App release 开启 `isMinifyEnabled = true`，devRelease / prodRelease 共用配置。资源压缩仍为 false，R8 full mode 仍为 false。构建命令：`./gradlew :app:assembleDevRelease`。

## 已核查的入口

| 场景 | 代码 / 依赖 | 结论 |
| --- | --- | --- |
| Gson 反序列化 | metrics 的 RevenueConfigItem，两个收益上报器 | name / rate 都有 @SerializedName；Gson 2.11.0 自带规则保留注解字段和模型，允许字段改名但 JSON key 不变。 |
| Gson 序列化 | FirebaseReporter / ThinkingReporter | 输入为事件 Map，key 为字符串，不依赖业务字段名。 |
| 接口、配置、本地 JSON | DramaApi、提现、PushConfig 等 | JSONObject / JSONArray 按显式 key 手工读写，无需整体保留 data class。 |
| Room | AppDatabase / EconomyDatabase 及生成的 _Impl | room-runtime 的 consumer rules 保留 RoomDatabase 子类；本次 R8 seeds 已包含两个数据库及实现类。实体由生成代码直接访问，无需整包 keep。 |
| WorkManager | PushPeriodicWorker | work-runtime 自带规则固定 Worker 类名、保留构造函数；本次 seeds 已确认构造函数保留。 |
| 系统组件与通知跳转 | Manifest 中的 Activity / Service / Receiver / Provider；MainActivity::class.java.name | Manifest 生成规则保护组件入口；通知目标由类引用生成，没有额外硬编码业务类名。 |
| WebView / JNI / Parcelable | 自有源码无 JS bridge、native 方法或自定义 Parcelable 实现 | SDK 自带 consumer rules 和 Android 默认规则处理相关入口，不新增全局规则。 |
| 广告反射 | bill 1.0.51_preloading.3 的 AdMobReflectionUtil（发布字节码 ads.util.i）、GMA Next-Gen 1.2.1 | 已核查字段查找与 AdValue 反射构造；bill 自带预加载字段路径保留规则，GMA 自带 ads_mobile_sdk 名称/成员保护，seeds 含 AdValue 构造函数。 |
| SDK Gson 模型 | bill 的广告配置和点击保护模型 | 发布字节码含 SerializedName，沿用 Gson 自带规则。 |
| Adjust / ThinkingAnalytics | 5.4.3 / 3.2.3 | AAR 带 consumer rules，App 构建自动合并。 |
| 类名用于日志 | javaClass.simpleName / this::class.simpleName | 部分诊断文本可能变短；不作为反射加载入口，不需要为日志保留全部业务类。 |

本次静态核查未发现必须新增的项目 keep 规则；不添加重复或全包保留规则。

## 配置注意点

- metrics/proguard-rules.pro 仅配置在 library 自身的 proguardFiles，且 library 未独立 minify；它不是传给 App 的 consumer rules，不能依赖该文件保护宿主。当前需要的 Gson / Adjust / ThinkingAnalytics 规则来自依赖自身。若以后增加模块私有反射入口，应新增精确的 consumerProguardFiles 规则。
- bill 的 consumer rules 包含全局接口、构造函数、component / copy 方法保留，以及多个 SDK 整包 keep。这会限制混淆与压缩效果；宿主不能通过增加规则撤销这些保护，应在 SDK 上游收窄后再验证。
- 构建报告快手 SDK 缺少 com.kwad.sdk.datacollection.KsSafetyPrivateDataController，以及 Kotlin Companion 警告。keep 不能生成缺失依赖；这需要在 SDK 依赖层单独核查，不用全局 dontwarn / ignorewarnings 掩盖。
- Crashlytics mapping 自动上传目前关闭；mapping.txt 需与 APK 一起留存，供崩溃反混淆。
- 静态核查和构建不能替代混淆包在设备上的广告加载、收益回调、推送、数据库和提现回归。

## Chartboost 5.3.0 缓存写入修复（2026-10-08）

- `chartboost-mediation-sdk-5.3.0.aar` 的 `proguard.txt` 包含 `-printmapping build/outputs/mapping/release/mapping.txt`。R8 将该相对路径解析到解包后的 AAR 目录，写入 Gradle 的 immutable transform workspace，导致后续构建报 `The contents of the immutable workspace ... have been modified`。
- App 应用 `gradle/sanitize-chartboost.gradle.kts`，通过可缓存的 artifact transform 生成 AAR 副本，只移除这条输出指令。其他 ZIP 条目的内容和全部 keep 规则保持不变；原始依赖缓存不会被修改。该修复精确匹配 5.3.0，升级依赖后应检查上游是否已修复并移除此脚本。
- 若本机已有受污染的缓存，先执行 `./gradlew --stop`，再将错误中指定的单个 transform workspace 移出 `~/.gradle/caches/9.2.1/transforms/`，让 Gradle 重新生成。仅重新生成缓存无法防止原始规则在下一次 release 构建时再次写入。
- Android 官方文档明确说明库的 consumer rules 不应包含 `-printmapping` 等全局选项：[Optimization for library authors](https://developer.android.com/topic/performance/app-optimization/library-optimization)。
- 验证：`./gradlew :app:assembleDevRelease` 连续两次成功（首次 6m 30s，第二次 3s，112 个任务 up-to-date）。首次 R8 执行前后逐文件 SHA-256 一致，缓存内未生成 mapping；应用映射位于 `app/build/outputs/mapping/devRelease/mapping.txt`。合并规则仍包含 Chartboost keep 规则，AAR 对比确认仅删除指定的输出指令。已有 Kuaishou 缺失类 / Companion 警告仍存在。

## 本次构建验证

- `assembleDevRelease` 成功（8m 33s），APK 约 47 MB，apksigner 验证 v2 签名通过。
- 版本 1.0.5.2 / versionCode 10；dev applicationId 为 com.leafmotivation.quizguessoncolor。
- mapping 中 DramaApi -> rd.b；RevenueConfigItem -> dk.g，name / rate -> a / b；收益模型字段仍保留，JSON 名由注解提供。
- AppDatabase / EconomyDatabase 及 _Impl、PushPeriodicWorker 的类名保留。
- 最终 configuration.txt 确认 Gson、WorkManager 和 bill 预加载字段规则已合并；Pangle 的 pag-sdk-ad-unfat-8168-20260722151722-release/proguard.txt 带入了全局 -ignorewarnings。因此 BUILD SUCCESSFUL 不代表缺失类警告已经解决。
- 产物位于 app/build/outputs/apk/dev/release/；映射位于 app/build/outputs/mapping/devRelease/mapping.txt。
- 未安装到设备或执行运行时回归。
