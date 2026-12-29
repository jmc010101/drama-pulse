# 推送埋点（2026-09-21）

本次新增 `Notific_*` 事件，原有 `push_permission_dialog_show`、`push_permission_result`、`push_permission_status`、`push_intercept`、`push_send`、`push_click`、`fcm_receive` 保留原触发位置及属性白名单。

## 事件与触发时机

| 事件 | 当前触发场景 | 属性 |
| --- | --- | --- |
| `Notific_Allow_Start` | 请求系统通知权限，或任务页跳转通知设置前 | `Notific_Allow_Position` |
| `Notific_Allow_Result` | 系统授权回调、通知设置返回；启动时已具备权限 | `Notific_Allow_Position`、`Result` |
| `Notific_Pull` | 收到 FCM 透传数据消息；调试 FCM 模拟入口沿用同一链路 | `topic` |
| `Notific_Show` | 普通通知发布成功并通过前台复查；常驻通知实际发布成功 | 通知公共属性 |
| `Notific_Click` | Activity 消费通知打开 Intent；常驻播放/暂停按钮操作 | 通知公共属性、`from_background`（布尔） |
| `Notific_Enter` | 通知打开 Intent 已消费，且 Activity 执行 `onPostResume` | 通知公共属性 |
| `Notific_Show_Fail` | 推送评估被当前权限、通知开关、静默、前台、配额、间隔规则拦截 | `reason`、`Notific_Type` |

展示事件表示客户端成功发布通知，不代表用户已看见。收到 FCM 本身不记展示。点击仅记录点击，Activity 恢复后才记进入；后续普通恢复不会重复记进入。

## 属性口径

- `Notific_Type`：数值，`1` 本地推送、`3` FCM 透传触发的推送、`4` 常驻推送。产品确认全部 FCM 都是透传数据消息，类型 `2` 不接入。
- `Notific_Position`：数值，`1` 普通消息通知、`2` 常驻通知。
- `Notific_Priority`：字符串，与客户端构建通知时的优先级一致；普通通知 Android 13+ 为 `high`，更低版本为 `default`，常驻为 `low`。不是 FCM 网络传输优先级。
- `event_id`：通知样式，当前普通通知 `reward_v1`，常驻通知 `permanent`。原有 `push_id` 仍是单次推送 ID。
- `title` / `text`：实际发布的标题、正文，写入 PendingIntent，点击和进入沿用该份内容。升级前已经发布的旧通知没有这些属性，兼容为空字符串。
- `from_background`：根据 Activity 的启动、恢复、停止状态判断；后台及冷启动为 `true`，前台为 `false`。后台 Activity 重启的 `onStart` 不提前改变此字段，等到恢复后才切换到前台，避免热启动点击误报。
- `topic`：实际 FCM `/topics/` 来源的主题名；点对点消息及本地调试模拟为空字符串，不伪造 `ALL` 订阅。不另传 `time`，使用事件时间。

## 权限结果与入口

| 字段 | 值 | 含义 |
| --- | --- | --- |
| `Notific_Allow_Position` | `Appstart` | 启动权限流程 |
| `Notific_Allow_Position` | `TaskTab` | 任务页系统授权或通知设置入口，包括设置返回 |
| `Result` | `allow` | 本次系统请求允许，或设置返回时权限已开启 |
| `Result` | `denied` | 本次未授权，且未确认永久拒绝（包括关闭弹窗、状态不明）；或设置返回时仍未开启 |
| `Result` | `denied_forever` | 本次未授权，且 Activity 的权限 rationale 从请求前的 `true` 变为回调时的 `false` |
| `Result` | `allow1` | 启动时已具备通知权限，无需本次请求 |

按用户要求修正原表拼写：`reson` → `reason`，`deined_forever` → `denied_forever`。

权限结果仅对本次请求观察到的 `true → false` 变化报告永久拒绝。首次或反复关闭弹窗的 `false → false`、进程重建后缺少请求前状态、读取状态失败等情况均保守记为 `denied`；`denied` 不保证系统仍可弹窗。启动和任务页各自记录请求前状态，结果或设置返回后清理，不影响原有拒绝次数、弹窗策略及 `push_permission_*` 事件。

原表 `Scan`、`Read`、`HomeScreen`、`SplashScreen`、`SDK` 不直接套用到当前业务；现有真实入口为启动和任务页。`TaskTab` 是本次补充的入口枚举。任务页还可能打开系统设置，因此 `Allow_Start` 表示发起授权流程，不保证一定出现系统弹窗。

## 失败原因

`reason` 使用实际业务原因码，`Notific_Type` 单独区分来源，不把来源拼入原因字符串。

| reason | 场景 |
| --- | --- |
| `permission_denied` | 缺少 Android 通知运行时权限 |
| `notification_disabled` | 运行时权限满足，但系统 App 通知开关关闭 |
| `channel_disabled` | 普通通知渠道关闭 |
| `disabled` | 远端推送总开关或类型开关关闭 |
| `quiet_hours` | 当前处于配置的静默时段 |
| `foreground` | App 在前台，或发送期间切换前台后立即撤回 |
| `daily_limit` | 当前类型/配额键达到每日次数限制 |
| `daily_disabled` | 类型每日上限配置为 0 |
| `frequency_5m` | 未满足共享推送间隔；沿用已有原因码名称，实际时长仍以配置为准 |

常驻通知权限/渠道被关闭时归入 `permission_denied` / `notification_disabled`，并携带类型 `4`。没有候选内容、业务尚不满足条件、重复触发/已发送阶段，不伪装成展示失败。当前不存在新用户冷却规则，不上报 `new_user_cooldown`。

常驻通知按通知 ID 和标题/正文等公共属性去重：播放时间、进度刷新及 Service 重复更新不重复记展示；内容变化或隐藏后重新展示会记新展示。常驻播放/暂停操作只记点击，不记进入 App。

## 验证

- 旧埋点属性白名单兼容、新事件字段类型及权限枚举测试。
- 推送模块单元测试：点击/进入分离、重复恢复去重、后台播放控制、失败原因及上报异常隔离。
- Android 测试：Intent 属性传递及单次消费、常驻通知刷新/重现的展示去重。
- Android 16 真机已覆盖系统授权弹窗、通知发布/点击/进入及规则拦截，见 [真机回归记录](notific-device-regression-2026-09-21.md)。线上 FCM 网络下发和统计后台入库仍未验证。

## 2026-09-22 异常隔离补充

- 复用现有 `ReportDataManager` → 数数/Firebase 链路，不额外创建线程队列、容量限制或丢弃策略。当前数数 SDK 3.2.3 的 `track()` 会复制属性并交给内部 `TrackTaskManager` 队列处理。
- 原有 `push_*` 和 `fcm_receive` 的调用方式、字段和业务条件保留。旧权限事件先执行，再采集新增权限结果；新增事件的 reporter 调用异常被隔离。
- 新增 Intent 附加信息写入、读取、清理失败时隔离异常；无法读取时使用兼容字段，原通知目的地和一次性消费继续执行。常驻通知文案、权限诊断及生命周期注册也隔离异常。
- 常驻通知提升为前台服务后的新增展示判断只读取权限和现有渠道状态，不再额外创建渠道；原服务状态先更新，再执行新增统计。
- SDK 内部异步不代表整个封装调用完全无阻塞：现有 `FirebaseReporter` 在 Analytics 未就绪时仍可能同步等待初始化。本次不改变公共统计封装，先前用人为慢 reporter 的测试不能证明数数 SDK 同步执行网络上报。
- 验证通过：74 个推送模块单元测试、9 个 App 旧埋点兼容测试，以及 7 个 Android 12L/API 32 模拟器测试，覆盖附加信息读写/清理异常下的原路由与单次消费、常驻文案异常和生命周期注册重试。本次未连接真机，未重新验证统计后台入库。
