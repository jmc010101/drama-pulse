# 提现营销推送

类型：`cash_out_marketing`。`push` 模块内独立控制器：`CashOutMarketingPushController`；配置仓库：`CashOutMarketingConfigRepository`。

## 模块边界

- `push`：文案和策略 assets、在线 key、配置解析/缓存、买量与金钱功能门禁、顺序选文案、发送后保存进度，以及公共调度和通知展示。
- App 的 `CashOutMarketingDataSource`：仅提供业务数据快照，包括当前语言、买量状态、金钱功能开关和已格式化的普通前两档金额。档位/汇率依赖仍留在 App。
- App 的 `ReelPerksPushIntegration`：通过 `PushRemoteConfigProvider` 提供全局配置、普通文案、类型策略和营销文案四份在线 JSON；等待已有 `RemoteConfigCenter` 启动拉取，不在 `push` 重复接入 Firebase Remote Config。`PushCenter` 初始化配置仓库并刷新，App 不再维护新类型的配置管理器或文案轮询控制器。

## 配置

营销文案单独维护，营销策略合并到统一推送策略。Firebase Remote Config 参数均为 **字符串**：

| 用途 | 静态文件（`push/src/main/assets/push/`） | 在线 key |
| --- | --- | --- |
| 文案 | `cash_out_marketing_content.json` | `cash_out_marketing_content_config` |
| 全局配置 | `push_global.json` | `push_global_config` |
| 类型策略（含 `types.cash_out_marketing`） | `push_policy.json` | `push_policy_config` |

### 策略配置

- `enabled`：默认 `true`。
- `rules.paidOnly`：默认 `true`，只有当前归因为 `PAID` 的用户有效；`false` 可同时覆盖自然量。归因未就绪按自然量处理。
- `dailyLimit`：默认 `-1`（不限次数）；`0` 禁用；正整数为本类型每日上限。原主推送各类型的每日上限不变。
- `triggers`：默认 `APP_BACKGROUND`、`DEVICE_UNLOCK`、`PERIODIC_WORK`、`SERVICE_TIMER`、`FCM`；可用数组缩小触发范围，空数组不触发。

以下为 `push_policy.json` 的 `types.cash_out_marketing` 节点：

```json
{
  "triggers": ["APP_BACKGROUND", "DEVICE_UNLOCK", "PERIODIC_WORK", "SERVICE_TIMER", "FCM"],
  "dailyLimit": -1,
  "slot": "cash_out_marketing",
  "destination": "home",
  "rules": { "paidOnly": true }
}
```

线上使用完整 `push_policy.json` 作为 `push_policy_config` 的值，保留 `flowOrder`、`flows` 和所有类型；不支持只下发上述节点或 `{"enabled":false}`。关闭营销时，将完整策略中的 `types.cash_out_marketing.enabled` 改为 `false` 即可，无需下发文案。`triggers`、`destination` 必填，`slot` 缺省为本类型，通知槽固定为本类型，目标固定为首页；省略 `enabled`、`dailyLimit`、`rules.paidOnly` 时使用上述默认值。若要移除此类型，需同时移除引用它的链路及 `flowOrder` 中对应的链路 ID；仅临时关闭时使用 `enabled=false`。

现阶段线上尚未配置推送参数，默认直接读取包内统一策略。没有独立营销策略 key，也不做旧格式兼容。

### 文案配置

- `messages`：非空数组，按数组顺序循环。每条有唯一稳定 `id` 和 `locales` 对象，后者以语言标签为 key，例如 `en`、`zh-CN`、`pt-BR`。
- 每条的 `locales.en` 必填，作为缺译时的回退。各语言必须有非空 `title`、`body`；可配置 `compactText`、`cta`、`compactCta`。折叠文案默认使用正文；按钮缺失时默认 `View now` / `View`，配置非英语文案时应一并提供按钮翻译。包内所有语言均有对应按钮翻译。
- 金额占位符只支持 `{amount1}`、`{amount2}`，币种符号已包含在替换值中。
- 内置覆盖 App 的 32 套基础语言，每种语言均包含 22 条标题、正文和按钮，共 704 份文案。按当前 App 语言选择，`push_language` 上报 App 语言标签；货币仍由所选国家/地区决定。
- 地区选项复用基础文案：各英语地区 → `en`，各西语地区 → `es`，香港繁中 → `zh-TW`，坦桑尼亚 → `sw`，沙特/阿联酋 → `ar`。巴西与葡萄牙分别使用 `pt-BR` / `pt-PT`。语言缺失时回退该条英文。
- 模板固定 `reward_v1`，图标固定 `withdraw`，点击固定打开首页。

文案文件提供完整 `messages` 数组，不包含 `enabled`、`paidOnly`、`dailyLimit` 或 `triggers`。22 条英文正文和 ID 保持不变。新版结构示例（正式更新请使用完整文案池）：

```json
{
  "messages": [
    {
      "id": "cash_out_ready",
      "locales": {
        "en": {
          "title": "Cash out time",
          "body": "Cash out time — your {amount2} reward is ready to withdraw. Tap to see your balance.",
          "cta": "View now",
          "compactCta": "View"
        },
        "zh-CN": {
          "title": "提现时间到了",
          "body": "提现时间到了——你的 {amount2} 奖励已可提现。点击查看余额。",
          "cta": "立即查看",
          "compactCta": "查看"
        }
      }
    }
  ]
}
```

只支持本迭代的 `id + locales` 格式，不读取扁平英文格式，也不按 ID 从包内补译。有效远端文案完整覆盖文案配置；缺少当前语言时使用该条 `en`。语言标签统一规范大小写及下划线，重复标签或非法文案会拒绝该份配置。

### 加载与更新

配置随共享 `RemoteConfigCenter` 启动拉取刷新，不额外 fetch。初始化时优先使用有效缓存，再回退 assets。

- `push_global_config` 单独控制总开关、静默、共享冷却及默认 15 分钟的前台服务定时检查（WorkManager 独立固定 30 分钟），独立解析/缓存。只下发全局配置即可生效，无效文案或类型策略不会阻止合法全局配置更新。定时设计见 [push 模块说明](../push/README.md#全局配置与定时入口)。
- `push_content_config`（普通文案）和 `push_policy_config`（统一策略）组合校验、成对缓存。可以只配置其中一个参数，未配置的部分沿用当前有效配置；组合校验失败则保留上一组有效配置。首次只下发统一策略时，普通文案使用包内内容。
- `cash_out_marketing_content_config` 独立解析和缓存；缺失或非法时沿用当前有效营销文案。营销文案非法不阻止合法统一策略更新，统一策略非法也不阻止合法营销文案更新。
- 每次调度把营销文案加入统一配置快照，策略中的开关、额度、触发源和受众条件保持不变。营销内容更新不会重新开启已关闭的类型。

更新文案需提供完整非空数组；重复 ID、空正文、非法金额占位符等会拒绝该份更新。链路顺序和兜底条件统一读取策略；营销文案加载只补充内容和文案顺序，不创建、移动或改写链路。

## 触发与优先级

链路与链路内类型均由数组明确顺序，JSON 对象字段的排列位置不参与排序。统一策略中的相关字段如下（下发时仍须保留完整 `types`；全局字段已拆至 `push_global_config`）：

```json
{
  "flowOrder": [
    "main",
    "retention",
    "main_fallback"
  ],
  "flows": {
    "main": {
      "triggers": [
        "APP_BACKGROUND",
        "DEVICE_UNLOCK",
        "PERIODIC_WORK",
        "SERVICE_TIMER",
        "FCM"
      ],
      "priority": [
        "check_in",
        "withdraw_sprint",
        "treasure_chest",
        "new_episodes"
      ],
      "maxPerTrigger": 1,
      "onlyIfNoPriorDelivery": false
    },
    "retention": {
      "triggers": [
        "FCM"
      ],
      "priority": [
        "retention"
      ],
      "maxPerTrigger": 1,
      "onlyIfNoPriorDelivery": false
    },
    "main_fallback": {
      "triggers": [
        "APP_BACKGROUND",
        "DEVICE_UNLOCK",
        "PERIODIC_WORK",
        "SERVICE_TIMER",
        "FCM"
      ],
      "priority": [
        "cash_out_marketing"
      ],
      "maxPerTrigger": 1,
      "onlyIfNoPriorDelivery": true
    }
  }
}
```

- `flowOrder`：必填，按数组从前往后执行，必须恰好包含 `flows` 中的所有链路 ID，不得重复或遗漏。
- `flows.<id>.priority`：必填，按数组从前往后评估该链路的类型；不满足条件或未成功展示时继续后一个类型，达到 `maxPerTrigger` 后结束本链路。不得为空、重复或引用未配置的类型。
- `onlyIfNoPriorDelivery`：默认 `false`；`true` 表示仅当前面已执行链路均未成功发送时才参与。该条件适用于任意链路，和链路 ID、类型 ID 无关。
- `maxPerTrigger`、链路/类型 `triggers`、共享频控继续生效。`onlyIfNoPriorDelivery=false` 不会绕过冷却。

包内默认仍为主链路（签到 → 提现冲刺 → 宝箱 → 新剧集）→ 召回（仅 FCM）→ 营销兜底。营销配置为 `onlyIfNoPriorDelivery=true`，因此只要主链路或召回本次成功发送过，就不再发送营销，即使开发工具将冷却设为 0 也一样。旧链路之间保持原有行为。

后续类型可以加入某条链路的 `priority`；需要独立触发条件或兜底条件时，在 `flows` 增加链路并在 `flowOrder` 指定位置。如果新链路也配置 `onlyIfNoPriorDelivery=true`，前一条营销兜底发送成功后，它同样会跳过。新增业务类型仍需接入对应控制器、数据和文案，调度器无需为其新增排序特例。

在线调整 `flowOrder` 或 `onlyIfNoPriorDelivery` 会实际改变调度行为；默认的“营销最后、仅兜底”由配置体现，不再由代码强制覆盖。

新类型仍受金钱功能开关、通知权限/渠道、前台拦截、共享总开关、共享静默时间、共享冷却和 FCM 去重约束。默认共享间隔为 300 秒，静默为设备当地时间 02:00–08:00；每日不限不代表绕过冷却。FCM 数字角标沿用买量门禁，新类型使用自己的稳定通知槽。

## 顺序与文案

内置 22 条。第一次取数组第一条，成功展示后记录 `last_shown_id`；下一次取该 ID 在当前数组中的后一条，末尾回到第一条。持久化使用独立 SharedPreferences，重启继续。评估、被拦截、系统展示失败及展示期间回前台撤销都不会推进。

配置更新保持相同 ID 时按更新后的数组继续；上次 ID 被删除时从第一条开始。不同语言共用同一个 ID 及循环进度，切换语言不重置序号。候选顺序和实际显示内容使用同一份调度配置快照，避免在线刷新导致文案和序号错位。开发工具“清理推送发送记录”清除公共频控记录，不重置这个独立文案进度。

按需求，文案不匹配真实余额、订单、任务、签到天数、奖励有效期、活动或星期状态。所有 22 条均参与通用循环。为适配普通前两档，部分“翻倍”改为“加奖/提升”表达；其它状态含义保留。第 22 条使用第二档为门槛、第一档为额外奖励。

## 金额

每次评估从 `WithdrawConfigManager.load()` 获取当前生效档位，过滤 `isSpecial`，按基准金额升序取前两档。不按页面可见性、签到、抽奖隐藏或提现历史过滤。当前内置为 `tier_03 / tier_04`，美元 `$100 / $300`。

按当前市场格式化，特殊提现市场优先使用档位地区固定价，缺失时按 `withdrawal_market_config.json` 中的本地固定汇率转换；其它市场复用普通金额换算口径。金额不取实际用户余额，不硬编码美元或第三档金额。少于两档则本次不发，也不推进文案。

## 验证

`push` 单元测试覆盖原链路优先、零冷却时互斥、无限/有限/零日额度、22 条有序解析、地区语言复用、缺译英文回退、格式校验、统一策略开关/额度/受众与文案独立管理、买量/金钱功能/档位数据门禁、控制器成功后推进与重启/回绕。Android 真机测试另覆盖只下发策略、无效更新回退、缓存恢复及仅更新普通文案时保留统一策略。App 测试只负责 32 套应用语言覆盖、地区金额数据适配和埋点映射。`copy_variant` 保留每条配置 ID，用于发送、点击和拦截分析。

### 2026-09-15：Android 文案解析与切后台回归

真机发现占位符正则的右花括号未转义：桌面 JVM 可以解析，但 Android 抛出 `PatternSyntaxException`，导致整份内置文案加载失败、营销文案不可用。现改为两侧花括号均显式转义，并增加 Android 仪器测试，直接使用设备的正则和 JSON 实现读取 22 条内置文案，验证非法占位符拒绝、配置链路读取及中文金额替换。

日志 Tag 仍为 `CashDramaPush`。启动打印「提现营销配置加载结果」，包含文案来源和文案数量（策略现统一由 `PushConfigRepository` 管理）；配置读取或解析异常打印「提现营销配置异常」。配置不可用时每次调度也会记录「兜底推送配置异常」，不会再只显示旧链路结果。

三星 SM-S931U1 / Android 16 实测：沿用当前买量配置与 0 秒调试间隔，旧主链路每日额度已用完。16:18:58 切后台成功显示 `cash_out_ready`，中文金额为 `$300`；点击返回首页，16:19:44 再次切后台显示 `withdrawal_processing`，持久化的 `last_shown_id` 随之更新。未修改在线参数、日额度或调试间隔。push 的 42 项单元测试、Android 仪器测试、开发 APK 构建及生产 Kotlin 编译通过。

### 2026-09-15：合并统一策略回归

营销策略已合并到 `push_policy.json` 的 `types.cash_out_marketing`，原有 `global`、`flows` 和其它类型的静态配置逐项比对无变化。47 项 push 单元测试、315 项 App 单元测试、2 项 Android 真机测试、开发 APK 构建及生产 Kotlin 编译通过。APK 内营销文案仍为 22 条 × 32 种语言，独立营销策略 asset 已移除。

三星 SM-S931U1 / Android 16 更新安装后，16:59:06 切后台：四个主链路类型均达到每日上限，召回不支持当前触发源，随后成功发送营销 `watch_credit_ready`。沿用设备当前印尼语和地区金额，日志目标页面为 `home`；未修改在线参数或清理实际 App 发送记录。

### 2026-09-15：链路优先级统一配置回归

新增显式 `flowOrder`，所有链路统一使用 `priority` 和 `onlyIfNoPriorDelivery`。营销文案加载不再创建或重排链路。默认顺序、原有全局频控和类型规则保持一致；52 项 push 单元测试、315 项 App 单元测试、3 项 Android 真机测试、开发 APK 构建及生产 Kotlin 编译通过。测试覆盖调整链路和类型顺序、通用兜底条件、追加第二条兜底链路，以及拒绝重复/遗漏/未知 ID。

### 2026-09-15：独立全局配置与 15 分钟定时检查

共享字段已移至 `push_global.json` / `push_global_config`，类型策略中的链路和类型配置逐项保持一致。复用原 WorkManager 唯一任务，默认周期从 30 分钟调整为 15 分钟；配置更新使用 `UPDATE`，A/B 前台服务没有变更。56 项 push 单元测试、315 项 App 单元测试、6 项 Android 真机测试、开发包构建和生产 Kotlin 编译通过。

真机测试覆盖仅全局参数生效/缓存恢复、全局与文案策略分别拒绝无效更新、旧 30 分钟任务更新后 ID 不变、重复应用配置不重置到期时间、周期修改、定时开关及总开关取消任务。开发包安装后日志确认周期为 15 分钟，系统已注册 `PushPeriodicWorker`；切后台仍按旧类型优先、营销兜底发送。以上没有修改线上 Remote Config。系统周期执行允许延迟，不保证准点。

### 2026-09-15：服务定时器拆为独立触发源

WorkManager 恢复固定 30 分钟，继续使用原唯一任务及 `PERIODIC_WORK`。`push_global_config.timer` 改为仅控制 A/B 共用前台服务内的循环，默认 15 分钟，触发源为 `SERVICE_TIMER`；五个非召回类型及其所属链路均加入该触发源，原有优先级与兜底条件不变。服务停止取消循环，重复通知更新不重置倒计时。A 原有 10 分钟无播放退出规则不变，可能先于首次定时到期退出。

所有入口共用串行调度及落账，并增加同类型 5 秒进程内防重，0 秒调试冷却也生效。63 项 push 单元测试、316 项 App 单元测试、6 项 Android 真机测试、开发 APK 构建和生产 Kotlin 编译通过。服务循环使用虚拟时钟验证首次延迟、重复启动、配置切换、停止取消、慢任务不重叠和异常后继续；防重验证多入口并发、慢评估排队、类型隔离与取消等待。真机验证已有 15 分钟 WorkManager 任务恢复为 30 分钟且 ID 不变，服务定时器配置不影响该任务。本轮未进行真实 15 分钟等待发送，也未修改线上参数。
