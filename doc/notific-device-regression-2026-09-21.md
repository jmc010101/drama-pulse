# Notific 埋点真机回归（2026-09-21）

设备：Samsung SM-S931U1，Android 16 / API 36。通过 USB ADB 连接，覆盖安装当前 DevDebug 包，保留 App 数据。

## 结论

7 个新增事件均在真机的 Firebase Analytics 和数数 SDK 上报日志中观察到。实测发现并修复一处后台热启动点击的 `from_background` 判断错误，修复后重新运行全部通知链路检查通过。

## 真机发现的问题与修复

14:35:57，本地通知触发成功后从后台点击，`Notific_Click.from_background` 错报 `false`。Activity 热启动可能先执行 `onStart`，再执行 `onNewIntent`；原来读取 ProcessLifecycleOwner 的前台状态，此时已经切为前台。

新增事件改为独立跟踪 Activity 的启动、恢复和停止：`onStart` 不提前把通知点击判断切到前台，等到 `onResume` 才切换；所有 Activity 都停止才切到后台，应用内 Activity 切换仍保持前台。原有 `push_click.app_state` 的逻辑保持不变。增加两项生命周期顺序回归测试。

## 通过的检查

| 场景 | 结果 / 真机本地时间 |
| --- | --- |
| 启动请求通知权限 | `Notific_Allow_Start`，位置 `Appstart` |
| 系统已固定拒绝，再次请求 | 14:30:30，`Notific_Allow_Result=denied_forever`，旧权限埋点保留 |
| 清除系统拒绝标记后，在真实系统弹窗点击不允许 | 14:34:49，结果 `denied` |
| 在真实系统弹窗点击允许 | 14:38:10，结果 `allow` |
| 启动时已有通知权限 | 14:38:18，结果 `allow1` |
| FCM 数据消息主题来源 | 14:38:17，构造 `/topics/notific_device_test`，通过实际 `onMessageReceived` 接收；`Notific_Pull.topic=notific_device_test` |
| FCM 点对点来源 | 14:38:18，`Notific_Pull.topic` 为空，没有伪造 `ALL` |
| FCM 数据触发真实通知发布 | 类型 `3`、位置 `1`、优先级 `high`；系统 NotificationManager 中存在对应通知 |
| FCM 通知 PendingIntent 打开 App | 14:38:18，`Show → Click → Enter`，标题、正文、样式、位置、类型、优先级一致，后台标志为 `true` |
| App 实际切后台触发本地通知，再热启动打开 | 14:38:20，类型 `1`，`from_background=true`，仅一次 `Enter` |
| 常驻服务实际发布与连续刷新 | 14:38:22，类型 `4`、位置 `2`、样式 `permanent`；连续 5 次进度刷新没有新增展示 |
| 常驻通知打开 App | 14:38:26，类型 `4` 的 `Click`、`Enter` 参数与通知一致 |
| 通知权限拒绝 | 14:35:03，FCM 接收后报告 `permission_denied`，没有误记展示；旧 `fcm_receive`、`push_intercept` 保留 |
| App 前台收到 FCM | 14:38:18，`reason=foreground`，没有误记展示 |
| 推送总开关关闭 | 14:38:28，`reason=disabled` |
| 配置静默时段 | 14:38:28，`reason=quiet_hours` |
| 类型每日上限为 0 | 14:38:28，`reason=daily_disabled` |
| 达到类型每日次数上限 | 14:38:33，`reason=daily_limit` |
| 未达到配置的推送间隔 | 14:38:33，`reason=frequency_5m` |
| 从真实系统通知栏点击通知正文 | 14:39:46，界面回到 App；`Notific_Click` 与 `Notific_Enter` 各一次，`from_background=true` |

通知链路检查使用临时 instrumentation APK，调用目标 App 的真实 FCM 接收入口、推送业务、NotificationManager、PendingIntent、Activity 和前台服务。测试监听器保留并转发到 App 原始 reporter，同时核对两个统计 SDK 的日志。

为让结果可重复，临时把候选类型收敛为现有 `new_episodes`，并修改本地缓存中的开关、静默、配额与间隔。非营销类型不支持 `dailyLimit=-1`（会被解析为 0），初版测试夹具已改成合法正数后执行；这不是 App 新缺陷。最终 12 项通知链路检查与单独的权限拒绝检查全部通过。

## 自动化验证

- 推送模块 74 项单元测试通过。
- App 埋点兼容与属性测试 9 项通过。
- 真机运行 `NotificationTrackingAndroidTest` 两项通过：Intent 内容传递/单次消费，以及常驻展示去重。
- App DevDebug 构建通过，`git diff --check` 通过。

## 恢复与验证边界

- 已恢复并逐文件核对 8 份推送相关偏好文件：配置缓存、调试间隔、发送记录、权限状态、活跃时间、角标、营销配置和权限任务状态；测试前不存在的文件已移除。
- 系统通知权限恢复为测试前的拒绝状态，保留 `USER_SET`、`USER_FIXED` 标记。
- 临时 instrumentation APK 已卸载；最新修复后的 DevDebug App 保留安装，测试结束时处于停止状态。
- FCM 使用构造的 `RemoteMessage` 调用实际接收入口，没有通过服务器和 Google FCM 网络真实下发，因此不代表 FCM 网络投递或统计后台入库已经验证。
- 任务页授权入口、常驻播放/暂停按钮、手动关闭通知渠道未在本次真机操作中覆盖；这些场景不能算本轮真机通过项。
- 原始资料在本机 `/tmp/notific-device-20260921/`，包括 SDK 事件 JSON、测试脚本、执行结果、通知栏 UI 结构和恢复校验。
