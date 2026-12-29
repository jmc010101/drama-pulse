# Push module

`:push` 是可独立移除的 Android 通知基础模块。它不依赖 ReelPerks 的业务数据库、页面或资源名。

## 职责边界

- 模块负责：App 压后台、设备解锁、WorkManager 周期任务、前台服务定时器、FCM 五种客户端入口；前台/权限/静默时段校验；按配置的多链路调度；频控和持久化账本；RemoteViews；通知点击、划走和 FCM token 客户端迁移。
- App 负责：安装模块、为原类型计算业务候选、提供营销类型的业务数据、映射图片资源、提供 Remote Config 原文和点击后的页面导航。
- 服务端负责：FCM 保活消息的发送时机和 high priority 设置。客户端只读取 FCM 实际优先级并触发本地校验。

所有客户端触发最终都进入 `PushCenter` 的同一调度路径。App 生命周期、解锁、固定 30 分钟 WorkManager、默认 15 分钟前台服务定时器和 FCM 复用同一套校验与展示逻辑。

FCM 触发且宿主提供的 `PushBadgeEligibilityProvider` 命中时，成功展示的通知会携带
1–16 随机桌面角标数字。包含营销兜底在内的 6 个稳定通知槽按新版数字计算，合计最多
96；App 冷启动或回到前台后，模块只撤掉实际携带随机角标的
FCM 通知，其他客户端触发或其他模块发布的通知不受影响。
Dev 精准闹钟复用 FCM 调度并遵循开发工具当前选择的用户渠道，便于分别验证自然量和买量。
实际显示为数字、圆点或不显示仍取决于设备 Launcher。

## 调试日志

Tag 默认仍为 `CashDramaPush`，总开关沿用宿主的 `PushLogger.setLogEnabled(...)`。默认精简输出：

- 成功发送主要显示两条 Info 日志：「推送命中」（触发场景、类型、文案分支）和「推送已发送」（实际正文、语言、目标页面、推送 ID）。
- 不满足条件时显示简短 Debug 日志：「推送未命中」只列类型、原因；整条链路不参与时用「推送跳过」列出受影响类型和原因。不会把未评估的类型记为业务条件不满足。
- 未发送保留一条「本次未发送」摘要；配置/候选异常和系统展示失败仍以 Warn 输出。
- 生命周期、频控数值、链路收尾与角标更新默认隐藏，不重复打印成功摘要。初始化、配置加载和 FCM 诊断日志继续保留。

需要查看每日次数、剩余冷却等完整字段时，可调用 `PushLogger.setVerboseLogEnabled(true)`，或者无需重装，执行：

```sh
adb shell setprop log.tag.CashDramaPush VERBOSE
```

详细信息以 Verbose 级别输出，Logcat 需允许该级别。恢复默认精简输出可将同一属性设为 `DEBUG`；代码开关若已开启，也需设回 `false`。以上仅控制日志，不改变调度、频控、埋点或通知内容。

## 配置

模块内置四份配置，对应四个 Remote Config 字符串参数：

| 静态文件（`src/main/assets/push/`） | 在线 key | 职责 |
| --- | --- | --- |
| `push_global.json` | `push_global_config` | 总开关、静默时段、共享冷却、定时检查 |
| `push_policy.json` | `push_policy_config` | 链路/类型顺序、触发源、类型开关、每日上限、通知槽、业务阈值 |
| `push_content.json` | `push_content_config` | 原有推送文案、语言、模板、图标、变量 |
| `cash_out_marketing_content.json` | `cash_out_marketing_content_config` | 营销文案池和语言 |

内置文案覆盖英语、巴西葡语、简体中文、繁体中文、日语和韩语；未配置的语言回退英语。签到提醒的特殊文案分支适用于所有 `supportsSpecialWithdraw=true` 的市场，目前包含巴西、美国和印尼。策略位于 `types.check_in.rules.specialWithdraw`：

```json
"specialWithdraw": {
  "minAccountAgeDays": 2,
  "minBalanceBrl": 100
}
```

当天未签到时，首次打开满 2 天 **或** 当前余额折算为 BRL 后达到 100，即选用特殊文案；两项均不满足或市场不支持特殊提现时使用普通签到文案。
`minBalanceBrl` 明确按巴西雷亚尔等值计算，保持原有金额门槛，不按各市场的 100 本币计算。候选仍受每日额度、共享频控等约束。
文案 ID 保留 `br_high_balance`，保持已有文案和埋点引用稳定；内置覆盖 32 种基础语言，包含巴西葡语、英语和印尼语，日志显示“特殊提现签到”。

普通文案和统一策略作为一组成对解析、缓存。策略引用的原有类型必须有普通文案；`cash_out_marketing` 的文案由独立文案仓库在调度前加入。
线上可单独设置 `push_policy_config` 或 `push_content_config`，未设置的部分沿用当前有效配置；组合校验失败时保留上一组有效配置。首次线上只设置策略时，普通文案使用内置内容。线上策略值须为完整 `push_policy.json`（`flowOrder`、`flows`、`types`），不再包含 `global`。
`push_global_config` 独立解析、缓存和回退：可只下发全局配置，不需要普通文案或类型策略；有效全局开关不会被无效文案/策略阻挡，合法类型策略也不会被无效全局配置阻挡。缺失值沿用当前有效配置，首次未配置时使用包内默认值。

当前三条链路按 `flowOrder` 顺序执行，共享同一个发送间隔：

1. `main`：签到 → 提现冲刺 → 宝箱 → 新剧集，每次触发最多展示一条。
2. `retention`：仅 FCM 触发的 24h/48h 流失召回。
3. `main_fallback`：营销兜底，`priority=["cash_out_marketing"]`，`onlyIfNoPriorDelivery=true`，仅前面链路均未成功发送时参与。

`flowOrder=["main", "retention", "main_fallback"]` 必须完整、无重复地列出所有链路 ID；各链路统一使用 `priority` 数组指定类型顺序。
`onlyIfNoPriorDelivery` 是通用链路字段，缺省为 `false`。链路之间不依赖 JSON 对象字段顺序，也不按类型 ID 特殊排序；文案加载不改写链路。
新增链路时将其写入 `flows` 和 `flowOrder` 即可复用这些规则。任意链路展示通知后，其它链路仍受相同冷却限制。

`cash_out_marketing` 的配置和控制器归属本模块。营销策略在
`src/main/assets/push/push_policy.json` 的 `types.cash_out_marketing` 下，统一使用 `push_policy_config`；
默认开启、`dailyLimit=-1`、`rules.paidOnly=true`。营销文案仍位于
`src/main/assets/push/cash_out_marketing_content.json`，使用 `cash_out_marketing_content_config`，独立缓存、回退。
App 仅通过 `CashOutMarketingDataProvider` 提供业务数据、通过 `PushRemoteConfigProvider` 提供在线原文。
包内策略将它排在现有链路之后，共享主链路的全局开关、前台/权限/静默校验、冷却和发送账本；
任一旧链路本次成功发送时（包括主链路、召回链路），即使冷却为 0 也不再发送营销兜底。每日默认无限制，22 条文案按数组顺序循环，
仅在成功展示回调中保存进度。配置及金额规则见 [提现营销推送](../doc/cash-out-marketing-push.md)。

## 全局配置与定时入口

`push_global.json` / `push_global_config` 的完整结构如下，根节点直接放全局字段：

```json
{
  "quietHours": { "start": "02:00", "end": "08:00" },
  "minPushGapMinutes": 5,
  "timer": { "serviceTimerIntervalMinutes": 15 }
}
```

- 全局、定时器和各推送类型的 `enabled` 均缺省为 `true`，包内省略该字段；需要关闭时，在对应节点显式设置 `enabled=false`。
- 全局配置控制普通/营销推送共享调度，A/B 常驻通知仍使用自己的配置与生命周期。
- 静默时段固定按设备当地时间判断，不提供 `timezone` 配置。
- `minPushGapMinutes` 是所有触发入口共享的发送冷却，单位为分钟，默认 5；解析范围为 0–1440，超范围会截到边界，0 表示关闭共享冷却。
- `timer.serviceTimerIntervalMinutes` 为不小于 15 的整数，单位为分钟，默认 15；现在仅控制 A/B 前台服务内的循环。`timer.enabled=false` 仅关闭服务定时器；全局 `enabled=false` 关闭普通/营销调度，同时停止服务定时循环、取消 WorkManager 任务，不停止 A/B 常驻服务本身。

| 周期入口 | 触发源 | 周期 | 生命周期 | 埋点 |
| --- | --- | --- | --- | --- |
| 前台服务循环 | `SERVICE_TIMER` | `timer.serviceTimerIntervalMinutes`，默认 15 分钟 | 随 A/B 共用前台服务启动/停止 | `foreground_service_timer` |
| WorkManager | `PERIODIC_WORK` | 固定 30 分钟 | 独立于前台服务，由系统调度 | `work_manager_timer` |

- 服务成功进入前台并更新通知后，启动唯一循环；先等待一个周期，再执行并等待统一调度完成，然后等待下一个周期。重复 `onStartCommand`、刷新通知、A/B 模式切换不会重置倒计时或创建第二个循环。A 的原有 10 分钟无播放退出规则保持不变，所以服务不足 15 分钟就结束时，不会触发第一轮。
- `finish()`、启动失败、停止常驻或 `onDestroy()` 都取消循环及正在等待/评估的定时任务；服务重建后重新等待一个完整周期。B 降级为普通通知时不运行服务定时器。不因定时器主动启动/复活前台服务，不补发休眠期间错过的多轮检查。
- 启动时使用有效缓存/包内配置；已有 Remote Config 启动刷新完成后，通过 StateFlow 更新正在运行的服务循环。周期变化会取消旧轮次并按新周期重新计时；相同配置不重置倒计时。配置未就绪时等待就绪再开始。
- WorkManager 复用唯一任务 `cashdrama_push_periodic_trigger`，使用 `UPDATE` 恢复/保持 30 分钟，保留任务 ID 和原入队时间。修改或关闭 `timer` 不影响 WorkManager；首次新建延迟 30 分钟，总开关关闭时取消任务。
- 两个周期入口默认均参与签到、提现冲刺、宝箱、新剧集和营销；召回仍仅支持 FCM。后续类型要参与服务定时检查，在所属链路和类型的 `triggers` 中加入 `SERVICE_TIMER`；参与 WorkManager 则加入 `PERIODIC_WORK`。线上已配置完整策略时，需要同步添加新的触发源。
- 参与检查不等于全部发送：继续按 `flowOrder`、`priority`、`maxPerTrigger`、兜底条件、买量门禁、每日额度、共享冷却执行。前台、无权限、静默时段直接跳过。切后台/解锁/FCM 不重置任一周期。
- 所有入口在同一个 `PushDispatchCoordinator` 锁内完成评估、展示和落账；另外按类型增加 5 秒进程内防重，使用入队前的单调时钟时间判断，避免慢评估期间排队的入口重复发送。即使共享冷却或调试间隔设为 0，仍执行防重；不同类型互不占用防重记录，只有成功发送才记录，开发工具清理发送记录时一并清除。
- 服务循环和 WorkManager 都不保证准点；系统休眠、省电可能延后检查。服务循环不持有唤醒锁，进程结束后停止；系统强行停止应用后需再次打开应用。
- 日志 Tag 为 `CashDramaPush`：服务循环打印「推送定时器配置」「前台服务定时器停止」；WorkManager 打印「WorkManager周期配置」。实际触发场景分别为「前台服务定时检查」和「WorkManager周期检查」；防重跳过简述为「同类型短时间重复触发（5秒防重）」。

参考：[Android 周期任务](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)、[更新已有任务](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/update-work)。

## App 接入

接入集中在 `ReelPerksPushIntegration`。公共面主要是：

- `PushCenter.install(...)`：进程初始化一次。
- `PushCenter.trigger(...)`：额外客户端入口需要手动触发时使用。
- `PushCenter.consumeOpenIntent(...)`：消费通知点击。
- `PushBadgeEligibilityProvider`：由宿主提供角标受众判断；ReelPerks 当前仅对买量用户命中。
- `PushPermission`：Android 13+ 冷启动授权尝试、启动页/任务页共用拒绝次数及系统设置跳转。

## 埋点

App 通过 `PushTrackingController` 实现并注入 `PushReporter`。推送模块在统一调度链路中产生
`push_intercept`、`push_send`、`push_click` 和 `fcm_receive`，控制器负责把模块内部的类型、
触发源和文案分支映射为对外埋点枚举，再交给 `ReelPerksAnalytics`。授权弹窗、授权结果、
系统设置返回后的真实权限状态也由同一控制器上报。

## Debug 日志

App 在 `ShortDramaApp.initializeCoreConfig()` 中使用 `BuildConfig.SHOW_LOG` 控制结构化 Logcat，tag 为 `CashDramaPush`。过滤命令：

```shell
adb logcat -s CashDramaPush:D
```

Logcat 的事件、字段、场景、类型和跳过原因均使用中文，主要事件包括：

- `收到推送触发` / `本次触发完成`：触发场景及最终展示类型。
- `跳过本次触发`：前台、无权限、静默时段、总开关或重复 FCM 等全局拦截。
- `跳过推送链路`：主链路或召回链路不支持当前场景，或者仍在冷却；冷却日志包含剩余秒数。
- `类型校验`：每个实际校验的类型只输出一条最终结果，包含命中/跳过、当天已发次数/上限，以及今日已签到、没有可用提现档位、宝箱倒计时未结束、未达到召回门槛、达到每日上限、召回阶段已发等具体原因。
- `通知展示成功`：最终展示的推送 ID、链路、类型、内容分支、稳定通知槽和触发场景。

当 `SHOW_LOG=true` 时，Profile 的开发工具还可用秒为单位本地覆盖共享冷却（线上字段为 `minPushGapMinutes`）（范围 `0–86400`，`0` 表示关闭冷却）。覆盖立即生效但不会改写 Remote Config；“恢复 JSON”会重新使用当前策略 JSON 的值。`SHOW_LOG=false` 时，即使设备上留有覆盖值也会忽略。

开发工具的“清理推送发送记录”会清除共享冷却、各类型当天已发次数、24/48 小时召回阶段记录和 FCM 事件去重。它不会清除间隔覆盖或配置缓存，也不会撤掉已经显示在系统通知栏中的通知。

Dev flavor 还提供 24h/48h 召回精准闹钟测试：按钮先将对应测试置为待命，App 下一次进入后台时，以该后台时间为起点设置真实的 `RTC_WAKEUP` 精确闹钟。测试时可把系统时间调整到日志记录的触发点；闹钟 Receiver 会进入与真实 FCM 共用的同步调度入口，因此前台拦截、静默时段、双链路、共享频控、每日上限和日志完全复用。`SCHEDULE_EXACT_ALARM` 权限与 Receiver 只存在于 `src/dev`，prod 合并清单不包含它们。

## 移除

删除 App 中 `ReelPerksPushIntegration.install(...)` 和通知权限/点击导航接入，移除 `app` 对 `project(":push")` 的依赖，再从 `settings.gradle.kts` 删除 `include(":push")` 即可。FCM messaging 依赖和 service 当前归属本模块；如果 App 仍需 FCM，需要在移除时自行接回。
