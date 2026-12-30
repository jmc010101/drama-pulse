# DramaPulse 广告接入与对账

接入依据为 [ReMax v1.0.1-rc01 README](https://gitlab.corp.touka.plus/remax-earning/remax-next-gen-sdk/-/blob/v1.0.1-rc01/README.md) 和[该标签源码](https://gitlab.corp.touka.plus/remax-earning/remax-next-gen-sdk/-/tree/v1.0.1-rc01)，提交 `ae7e7041`。版本由 `gradle/libs.versions.toml` 统一管理。应用移除了 Bill，保留 Core 1.0.15 和 metrics 的既有渠道、事件及收益上报器。

## 配置和展示

- `AppInitializer` 串行初始化 `RemaxAds`。只接入 AdMob、GAM、Pangle、TopOn 四个顶层适配器，由各自的 Manifest 注册。AdMob 原有的 AppLovin 下游桥接继续保留。UMP 由独立的 `remax-ump` 提供。
- `RemoteConfig.start()` 先读本地值，在线更新复用应用的 Firebase 拉取。按 `snapshot` 的渠道和配置一起生成 `StateFlow<AdConfig>`，叠加全屏原生单元、开发开关和当日停播策略。切换渠道用 `apply(paid)`。独立键通过 `readValue` 读取，包含 `Ad_Load_Config` 和广告 ID 中的 `fullNativeId`。广告位开关缺失或非法时默认关闭。
- `RemaxFullscreen` 用 `peekBids` 读取可用 `AdBid`，同一位置一次 `show` 完成跨形态选择与曝光前顺延。冷启动开屏和策略允许的普通激励可与插页竞价。热启动只取开屏缓存。钱包翻倍、转盘只用激励，须收到奖励并正常关闭。要求真实插页的任务禁止全屏原生替代。
- 钱包激励正常关闭时若尚未收到奖励，按此版本 SDK 的窗口最多等待 2 秒。同一次展示只发奖一次。失败、取消、等待超时均不发奖，普通广告不增加等待。
- 全屏原生按当前 `session_id` 首次有效的 `platform_callback/impression` 启动 800 毫秒计时，关闭或取消后停止追加插屏。仅收到收益时不触发追加。升级 SDK 时需复核该诊断信号及 `disposed` 字段。
- `NativeAdBar` 默认延续原生展示。在 dev 提现页开发工具的 `NATIVE_MAIN` 行可切换原生、标准横幅、按容器宽度自适应、向上折叠和向下折叠。SDK 的可折叠形式为 `BannerSize.Adaptive(widthDp, BannerCollapsible.TOP/BOTTOM)`。切换尺寸、停投或离开页面会释放容器。横幅自刷新由平台处理。
- 当天旧频控在首次启动时迁移，保留跨午夜最小间隔。重复点击保护只读旧数据库中今天的停播状态。触发停播时调用 `setPaused(true)`，次日按最新配置恢复。

## 事件和收益口径

| 入口 | 处理规则 |
| --- | --- |
| `AdDisplayListener` 和 `ads.events` | 负责展示、奖励、关闭结果和竞价等待。事件流无重放，业务收益只从统一的 `EventSink` 分发。 |
| `ad_position`、`ad_show_fail`、`ad_impression` | 同一次混竞使用一个会话，保留请求形态与实际形态。提交时捕获任务 `action_id`，按 `session_id` 关联后台回调。平台刷新逐帧使用独立会话。 |
| `ad_impression` | 定向发 ThinkingData。每个有效会话只结算一次，按实际形态和来源构造 `RevenueAdData`，经 `RevenueAdManager` 沿用 Firebase、Adjust 及折扣规则。SDK 的 `value` 是单次曝光金额，不能再除以 1000。 |
| MMUP、提现、账本 | MMUP 分开接收点击和曝光收益。提现完成事件只收有限、非负的 USD 金额，含零值。账本沿用原正值累加逻辑，在存储层转换为 micros。 |
| `ad_revenue_adjusted`、`ad_sdk_impression` | 迟到收益仅供 ThinkingData 对账，更新同会话后续交互信息。独立平台曝光信号不带金额。两者都不重复触发收益分发、目标或入账。 |
| 加载及预加载 | 普通加载按 `request_id` 去重，`pass_time` 按秒向上取整。诊断回调补齐 Google 池补货、过期与平台曝光信息。初次配置已禁用的 Google 池沿用原停池埋点，实际启停由 SDK 上报。 |

## 回归

```sh
./gradlew :app:testDevDebugUnitTest :metrics:testDevDebugUnitTest :push:testDebugUnitTest
./gradlew :app:assembleDevDebug :app:assembleDevDebugAndroidTest :app:assembleDevRelease
```

在已核实归属的设备安装本项目 devDebug 和独立测试包后，可用下面的命令回归。设备用例采用本地素材和受控回调，验证 SDK 展示、候选顺延、横幅刷新、迟到收益、平台发现、配置更新与升级迁移。

```sh
adb shell am instrument -w -e package com.kineticafeel.shortdrama.ad \
  com.leafmotivation.quizguessoncolor.dramapulse.test/androidx.test.runner.AndroidJUnitRunner
```

真实广告验收需使用平台登记的测试设备或测试广告位。按会话核对请求、实际展示形态和金额，分别检查原始收益、折扣收益、MMUP、提现完成事件与本地账本。广告平台无填充时不能据此判定收益链路已通过。
