# ReelPerks V1.0.1 需求与分支实现说明

核对日期为 2026-12-09。版本为 1.0.1（versionCode 2）。以 `feature/1.0.1_coin` 的 `f97e4cf` 为提交基线，对比其父分支 `feature/1.0.1` 的共同基点 `a489c15`。已提交差异含 15 个提交、240 个文件，其中 32 个二进制资源。本文也标明收尾核对时工作区中的领取失败文案调整。线上参数可能覆盖本文所列包内默认值。

业务范围为需求第 1–7 项、第 9 项引用的 V6 经济模型及第 10 项中 ReelPerks 新增埋点。第 8 项的 CashDrama 迁移已有单独说明。当前分支若又改动了迁移成果，如数据库版本、授权奖励、收益折扣键，本文仅记录这些后续改动对本次迭代的影响。 [需求正文][prd] · [经济模型 V6][v6] · [埋点方案][analytics] · [Figma V1.0.1][figma] · [第 8 项迁移](./reelperks-1.0.1-section-8.md)

## 1. 需求核心与对应关系

本次将原来多数直接发放的现金奖励换成固定数量的金币。用户在日常玩法中累计金币，按市场 eCPM 和用户分成兑换现金，现金提现继续受现行档位及资格约束。金币到账后可选看激励视频追加一份。兑换、奖金池和互动广告分别新增转盘现金、活动结算现金和游戏金币三条路径。

| 需求 | 当前实现 | 影响入口 |
| --- | --- | --- |
| §1 货币和兑换模块、§2 货币替换 | 金币独立余额，现金细化到 USD 微单位，经济数据用 Room 事务入账 | 所有发奖、兑换、提现、退款与历史 |
| §3 Discover | 顶部金币与现金分开显示，金币去 Tasks，现金去 Withdraw。宝箱改固定金币 | 首页余额、提现提示、宝箱 |
| §4 For U 与播放详情 | 共用可领取金币圆环、真实播放采样和所属期次的现金池覆盖进度 | 推荐流、播放详情、续播、切集、集间广告 |
| §5.1 Tasks 资源栏 | 金币、约合现金、起兑门槛、现金余额、两个操作按钮 | Tasks 与 Profile 共用资源栏 |
| §5.2 金币双倍 | 基础入账后可看激励追加同额金币，记录页补领 | 金币回执、Reward History |
| §5.3 金币兑换 | 默认起兑 20,000，余额向下取整至百位，一次完成现金结算 | Tasks、Profile、现金回执、提现余额 |
| §5.4 轮盘 | 成功兑换可发资格，当日使用，激励完成后抽本币现金 | Bonus Cash Spin 卡、兑换回执、Rewards |
| §5.5 现金池 | 本地 7 天期次、90% 有效单集覆盖、六类阶段任务、手动领期末现金 | Tasks、活动页、播放、签到、圆环、宝箱 |
| §5.6 互动广告 | OkSpin 内置 WebView，会话达时长且有额度后发金币，记广告收益 | Tasks、WebView、记录、提现广告收益分支 |
| §5.7 在线参数、§9 V6 | 已激活远端值、已验证缓存、包内默认三层取值 | 首次启动、离线、调价、换市场、活动开关 |
| §6 奖励历史页 | 同页 Rewards / Withdrawals 双分页、交易来源与双倍补领 | Tasks 默认 Rewards，Withdraw 默认 Withdrawals |
| §7 Profile | 设计中的双余额卡和兑换、提现接真实钱包状态 | Profile、全局到账与转盘弹窗 |
| §10 埋点 | 记录真实入账、转盘资格、现金池期次、互动广告会话等 | 事件 BI 与支付收益投递 |

## 2. §1–2 货币分账、奖励来源与领取

### 2.1 金币、现金、广告收益、提现权益

| 资产或状态 | 储存及单位 | 更新边界 |
| --- | --- | --- |
| 金币余额 | `coin_balance` 单行，整数 `Long` | 金币奖励、双倍追加、兑换扣减。调整金币的 Dev 工具只改余额 |
| 现金余额 | `balance.amountMicros`，1 USD = 1,000,000 微美元，首装 0 | 兑换、转盘、现金池、旧卸载挽留补差、提现扣减和适用退款 |
| 广告收益 | `ad_revenue`，同为 USD 微单位 | 独立于现金和金币的实际/估算收益口径，真实出款判断会读取。OkSpin 达标按 eCPM ÷ 1,000 增加 |
| 奖励流水 | `reward_entry`，`COIN` 或 `CASH`；金额有正负；保存来源、业务 ID、发生时刻等 | 余额更新与流水写入同一事务。现金流水保存发生时的本币金额字符串、市场和币种 |
| 提现档位和权益 | 旧提现配置、签到状态、观看进度基线、旧抽奖权益 | 按现行档位、观看进度、签到、频次、渠道、收款方式及广告收益判定，具体适用条件随市场 |

基本路径为 **达标 → 基础奖励写入金币 → 可选同额追加 → 金币兑换现金 → 按现有现金规则申请提现**。兑换转盘和现金池现金直接写现金余额。旧卸载权益仍可按现金目标补差，并写 `uninstall_privilege` 流水。退出挽留仍可读旧的 `dramaReward.bands` 做美元预估。不能从这些旧格式字段推断圆环仍按余额随机发现金。 [RewardWallet](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/RewardWallet.kt) · [RewardCenter](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/RewardCenter.kt) · [reward_config.json](../../app/src/main/assets/reward/reward_config.json)

### 2.2 基础金币与入口

| 来源 | 包内金额 | 达标、频次、入账 | 领奖广告及失败 |
| --- | ---: | --- | --- |
| 单次宝箱 `treasure_chest` | 1,000 | 本地日首次建状态后冷却 60 秒，成功后再等 60 秒。每日最多成功 20 次。成功时同时增加累计开箱与已解锁现金池宝箱进度 | 需要成功展示真实插屏。广告失败保留机会、次数和冷却状态。跨日或机会状态已变时复核失败 |
| 播放圆环 `drama_ring` | 1,000 | For U 与播放详情共用持久化单轮。有效前台播放满 30 秒，满后暂停累计；领取成功轮次加一、进度清零，并增加已解锁现金池圆环进度 | 需要成功展示真实插屏。播放详情可复用归属本轮的集间插屏 |
| 新人 `new_user` | 1,000 | 新人弹窗主动 Claim，账本固定键 `welcome`；关闭当前弹窗时余额不变，未有领取流水时后续启动仍可符合资格。主题和提示根据市场资格变化 | 通用插屏失败时仍发基础金币。入账后才启动满足条件的 Discover 金币飞行动画，回执在飞行结束后显示 |
| 累计观看 `total_drama` | 5,000 / 5,000 / 5,000 / 10,000 / 15,000 | 目标 10 / 20 / 30 / 50 / 80 集。累计计数按单剧首次到达的最高集号增量累加，与现金池 90% 覆盖规则独立，逐档手动领，每档一次 | 通用插屏失败仍发基础金币 |
| 累计解锁 `unlock_drama` | 2,500 / 2,500 / 2,500 / 2,500 / 5,000 | 目标 5 / 10 / 15 / 20 / 30 集，当前与累计观看共用新到达集数增量。领取只推进当前档，已达后续档需逐档领 | 同上 |
| 累计开箱 `box_reward` | 1,500 / 1,000 / 1,500 / 1,000 / 2,500 | 目标 3 / 5 / 8 / 10 / 15 次。一次开箱奖励与累计档奖励分别入账 | 同上 |
| 通知和悬浮窗授权 | 各 1,000 | 在 Tasks 发起授权或去系统设置，按真实权限与任务入口状态记录达标，回 Tasks 后出现领取动作。每个任务一档，权限返回本身只推进进度 | 点领取才尝试通用插屏。重复操作或重新授权不重复发本档 |
| 普通签到 `check_in` | 500 / 750 / 1,000 / 1,500 / 1,500 / 2,000 / 3,000 | 每本地日一次，仅上一日连续且未满七日才进下一档。断签和满七日后的下一次均回 D1。事务内更新金币、签到与提现周期，并记录已解锁现金池签到进度 | 先通过奖励时间门禁，再请通用签到插屏。广告失败仍发基础金币。跨日返回时重新核对预期日期 |
| OkSpin `interactive_ad` | 1,000 | WebView 会话有效时长达到 30 秒并返 App，日默认 5 次 | 本次 WebView 会话独立计收益，金币到账后可另看激励追加一次 |
| 现金池阶段 `cash_prize_pool` | 1,000–5,000 | 已解锁期次内按六类任务分组手动领取，部分组只加权重 | 有金币时走通用插屏，只有权重时直接提交 |
| 独立看激励 `rewarded_ad` | 配置 1,000 | V6 有此行，配置模型保留金额，当前 Tasks 无单独入口 | 待确认是否需要独立的奖励领取功能 |

跨页面共用 `RewardClaimFlowController`。普通基础奖励通过插屏入口请求广告，无填充、频控、广告位关闭或锁冲突时仍可提交业务奖励。宝箱与圆环传 `REQUIRED_INTERSTITIAL`，禁用全屏原生替代，未成功展示会提示失败并保留待领机会。钱包相关广告用互斥锁的 `tryLock` 避免排队，连续一次次领取仍可能分别尝试广告。广告后基础交易在 `NonCancellable` 代码块中复核市场并提交，业务进度继续校验档位、日期和轮次。 [RewardClaimFlow](../../app/src/main/java/com/kineticafeel/shortdrama/ui/components/RewardClaimFlow.kt) · [InterstitialAds](../../app/src/main/java/com/kineticafeel/shortdrama/ad/InterstitialAds.kt) · [任务目标](../../app/src/main/assets/reward/daily_tasks_config.json)

截至本次核对，领取失败的英语文案由已提交版本的 “Claim failed. Check your connection.” 改为工作区的 “Claim failed. Please try it again.”，资源键从 `reward_claim_failed` 改为 `reward_claim_error`。影响硬需插屏失败、双倍或转盘激励失败、通用钱包事务错误及现金池／OkSpin 相关异常提示。此差异只涉及提示文案，基础到账、资格消耗和会话结算分支按上表判断。 [失败文案](../../app/src/main/res/values/wallet_strings.xml)

### 2.3 签到抽奖与兑换转盘的边界

- 普通签到一周基础合计 10,250 金币。领取提交后，适用旧特殊提现规则的市场在 D2、D7 仍有旧抽奖。特殊日也照常发基础金币，关闭金币回执后才打开旧抽奖。展示配置继续读取 `reward_config.json`、`lottery_config.json` 与生效的提现档。
- 旧抽奖的奖格以广告收益门槛判定结果，影响提现档的可见/使用资格，成功出款走提现。兑换转盘使用独立资格和现金权重，赢得的金额当场入现金余额。两者的抽奖机会和额度独立。
- 提现周期继续依赖既有观看/签到判定。现金池有效观看、普通累计任务计数、播放圆环有效耗时各有各的达标口径，同一观看行为可以分别推进。 例如普通计数从该剧最高已达集号 2 直接到第 5 集时会将 3 个新增集号同时计入观看和解锁。现金池只计实际达到 90% 的集，圆环只算有效播放时间。累计和授权档在点击领奖时还需通过奖励时间门禁。 [CheckInController](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/tasks/CheckInController.kt) · [LotteryController](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/tasks/LotteryController.kt) · [提现配置](../../app/src/main/assets/reward/withdraw_config.json) · [普通观看和解锁计数](../../app/src/main/java/com/kineticafeel/shortdrama/data/PlaybackRepository.kt)

## 3. §3–4 与 §7 页面入口及播放

| 画板与入口 | 画板里的变化 | 当前代码及边界 |
| --- | --- | --- |
| Discover「首页 / 首页-缺省」 | 顶部并列金币与现金徽标，保留提现差额气泡和宝箱 | 金币显示本地化整数并跳 Tasks。现金跳 Withdraw，使用微美元统一余额格式，资产功能受总开关控制。设计中金币徽标示例带货币符号，实际显示金币整数 |
| 「For u」 | 左侧金币圆环，底部有金币视觉与 Tasks 入口 | 可拖动圆环使用共享进度，满后可点。页面不可见、被覆盖、处于 PiP 或播放无效时不累计 |
| 「首页-播放详情」及开始/暂停变体 | 圆环与轨道的金币视觉 | 同一套圆环，保留自动提示弹窗的旧在线策略，无发奖式自动领取。待领插屏后是否恢复播放取决于之前播放状态、前台生命周期及播放命令可用 |
| Tasks「任务-B」 | 钱包、七日签到、现金池/转盘/Play & Earn、任务项与历史入口 | 钱包、签到、符合市场条件的活动卡、Task List。普通任务使用累计观看、解锁、开箱、授权配置，设计中的具体日任务/金币数字为样例 |
| Profile「个人中心」 | 钱包与兑换、提现按钮，其下是历史、喜欢、收藏，仍有语言、反馈等入口 | 与 Tasks 共用 `WalletBalanceSection`、兑换和弹窗宿主。切换语言可能联动市场，按新市场刷新预估和币种 |
| 「新人奖励弹窗」与签到提醒 | 紫色活动弹窗、1,000 新人金币、签到日历；英语与葡语权益示例不同 | 新人金币来自生效配置。市场条件控制权益提示，签到金额以生效 D1–D7 配置为准。新币额不应从画板静态数字抄入代码 |

播放采样使用 `elapsedRealtime` 获取播放经过时间，用媒体位置计算看过哪些片段。每秒采样，监听暂停、播放结束、倍速、跳转与生命周期。只有前台、有效内容、位置向前移动且符合倍速容差的片段才可计入，跳播重置基线，停顿/缓冲/广告/PiP 不产生有效时长。区间用于现金池单集覆盖，真实经过时间用于圆环和现金池时长。圆环状态是设备内容应用内共享的单行 `watch_ring_state`，没有市场列。领奖时才绑定当前市场。

连续跳集在 `86199ff` 修复。切集先保存上一集进度并暂停，再走集间广告；同一目标加载重启时复用准备结果；实际换源前才更新已加载集号。异步存盘捕获同一时刻的集号、位置和时长，防止读到上一集片尾而将下一集误判为已播完。后续刷新字幕或片源需要回归同集加载、手滑切集、手选、自动连播与集间广告归属。 [DiscoverScreen](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/discover/DiscoverScreen.kt) · [ForYouScreen](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/foryou/ForYouScreen.kt) · [PlaybackRewards](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/player/PlaybackRewards.kt) · [PlayerScreen](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/player/PlayerScreen.kt) · [Figma For U][fig-foru] · [Figma 播放详情][fig-player] · [Figma Profile][fig-profile] · [Figma 新人][fig-newuser]

## 4. §5.1–5.4 钱包、双倍、兑换与转盘

### 4.1 双余额资源栏

Tasks 与 Profile 使用同一钱包组件。金币行左侧显示余额和 `≈` 本币估值，右侧显示 Exchange 与实际起兑值。现金行显示可供提现的本币余额和 Withdraw。金币均以本地化整数展示。金钱总开关关闭时 Tasks 进入占位，相关金额入口随各页门禁处理。

估计金额使用当前可取整到百位的金币和点击兑换同一公式，即使当前低于起兑门槛也可以显示估值。低于 100 金币的余数不含在估值里。现金余额与估值按市场币种精度向下取整，USD、BRL 常为两位，IDR 为零位，现金账本保留微单位。不足门槛时 Exchange 仍可点击，会直接提示还差多少金币。 [WalletBalanceCard](../../app/src/main/java/com/kineticafeel/shortdrama/ui/components/WalletBalanceCard.kt) · [WalletActions](../../app/src/main/java/com/kineticafeel/shortdrama/ui/components/WalletActions.kt) · [Figma 任务 A][fig-tasks-a] · [Figma 任务 B][fig-tasks-b]

### 4.2 双倍领取

1. 基础交易提交后生成金币回执，展示本次入账、领取后余额和可选广告按钮。点击 OK 只关闭回执，保存原流水和补领资格。
2. 弹窗或历史记录的双倍按钮提交 `base_grant_id`，发起 SDK 默认激励请求。条件包括总开关开启、原行为可双倍、当前没有相同追加流水。OkSpin 和现金池还要复核当前市场及对应活动可用性。普通基础奖励历史没有这两个活动的市场限制。
3. SDK 成功且收到奖励回调后，在事务内追加原金币金额，ID 为 `<baseGrantId>:double`。配置调价期间已经到账的奖励仍按原金额追加。若广告失败、用户提前退出广告、开关或市场变化不符条件，保留基础金币。
4. 追加到账弹窗展示本次新增额而非两次总和。Rewards 项按原领取日显示原金额加追加的合计，移除补领按钮。双倍不再次计作开箱、圆环、签到、现金池任务次数，也不增加瓜分权重。
5. 关闭开关只让入口和提交暂时不可用，历史基础流水依然保留。重新开启后符合条件的原奖励可补领，普通过期时长未在代码设置。进程死亡到广告回执与交易之间没有恢复凭证。

现金兑换本金、转盘奖金、现金池现金和提现历史没有双倍按钮。后续提交 `35f0a3e` 取消双倍和转盘的独立广告位标识，实际激励仍在。 [RewardClaimFlow](../../app/src/main/java/com/kineticafeel/shortdrama/ui/components/RewardClaimFlow.kt) · [RewardWallet](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/RewardWallet.kt)

### 4.3 整百兑换与数值实例

| 变量 | 当前定义 |
| --- | --- |
| 可兑金币 | `floor(实时金币余额 / 100) × 100`，一次兑换全部整百部分 |
| 实际起兑门槛 | `ceil(配置起兑值 / 100) × 100`，默认 20,000。比如配置 20,050，界面和失败提示按 20,100 |
| 基础现金 | `可兑金币 × 市场 eCPM × 用户分成 ÷ 1,000,000`，单位 USD。分成仅乘一次 |
| 入账精度 | 上式折成 USD 微单位并舍去尾数。再按当前市场固定汇率折成本币显示并写入交易快照 |
| 包内 eCPM | US 45.453、BR 11.045、ID 6.583，缺市场时 1 |
| 用户分成 | 默认 1.0，允许正数且 ≤ 1。0.70 表示基础金额的 70% 计入现金 |

美国区、分成 100% 可直接复算。19,750 金币提示还差 250、余额不变。20,000 金币换 909,060 微美元，界面 `$0.90`。21,250 金币扣 21,200，余 50。入账 963,603 微美元，界面 `$0.96`。本币余额可因微单位尾数后续累计而改变显示档位。配置与固定汇率来源见 [金币经济默认值](../../app/src/main/assets/reward/coin_economy_config.json) · [市场与汇率](../../app/src/main/assets/reward/withdrawal_market_config.json)。

`b0a4192` 的最终交互为一次点击直接结算，不弹金额输入或二次确认，也无基础兑换广告。点击时保存兑换条件，并用 busy 拦截连点。交易用数据库当前余额计算实际扣币，写负金币和正现金两条流水。相同有效兑换 ID 的重放返回旧结算，不再扣币或发资格。

转盘有奖项且当日已发资格未满时，先结束初始事务再校验远程时间，回事务内重新核对余额/市场/开关/资格数。远程时间失败时仍可正常兑换现金，无转盘资格。转盘关闭、市场不支持或额度满时不需等待该验证。成功后先展示现金回执，若本次发了资格，回执关闭才尝试打开对应转盘。回执关闭与否不改变已结算现金。

### 4.4 Bonus Cash Spin

- **资格发放**。每笔成功兑换最多发一次，写入 `exchange_spin_opportunity`。发放总量每日最多 3 次，已用及未用资格均计入发放数。查询发放数只按业务日，当前市场则决定哪些现存机会可用。关闭或换市场不修改已发资格，但会使相应入口不可用。关闭转盘、离页或重启可保留当天未用资格。
- **Tasks 入口**。有效奖项存在才显示卡片。该市场有可用机会显示红点。无可用机会、日内发放量仍有余时提示兑换获取；日内发放量已满时提示明日再试。进入时选当天符合市场的最早资格，可指定兑换 ID 以承接回执。
- **转盘界面**。已有资格才弹出，展示现金奖、最高奖、每日上限和到下一个本地零点的倒计时。`Get 1 Spin` 先过时间门禁再请求激励。未完成广告、当日变化、市场变化、活动关闭或资格已使用都不发钱。跨日资格记录仍可在库中，业务查询只选当天。
- **现金结算**。SDK 激励回调成功后用点击时奖项快照抽奖，权重按当前市场总和归一化。结算再次复核资格有效，并用发资格时的币种、汇率做 USD 微单位入账。奖励与 `used=true` 同事务；先提交再转动动画，动画结束展示现金回执。相同资格仅结算一次。奖项四位及以上用 K 级缩写，具体由货币格式器处理。

| 市场 | 本币六档现金奖 |
| --- | --- |
| US | 0.01 / 0.02 / 0.03 / 0.04 / 1.00 / 10.00 USD |
| BR | 0.05 / 0.10 / 0.15 / 0.20 / 5.00 / 50.00 BRL |
| ID | 10 / 20 / 30 / 40 / 1,000 / 10,000 IDR |

三个市场包内前四档各 24.99995，后两档各 0.0001，合计 100。在线字段允许使用相对权重，某档为 0 不会抽中。该转盘没有现金空奖，播放激励失败属于未结算结果。 [兑换与转盘实现](../../app/src/main/java/com/kineticafeel/shortdrama/ui/components/WalletActions.kt) · [Figma 轮盘][fig-spin] · [V6 经济模型][v6]

## 5. §5.5 现金池活动

### 5.1 期次与资格

固定从 2026-12-01 起每七个本地日历日一期。起止是本地零点对应的实际时间戳，夏令时切换可使一天超过或不足 24 小时。首期用设备时区，同市场后续期沿用已保存时区。提交时以活动期快照做跨日拆分。只有总开关开启、当前市场有奖池、到达活动日时才能参与。Tasks 预览可计算期次，首次有效播放才写入该期的规则、市场、币种、汇率和时区。已存期次的参数保持本期有效，现行开关或市场配置可以门控整期入口与领奖。

资格条件为本期累计三集有效观看，三集可以来自同一剧或不同剧。用期次 + 剧 ID + 集号去重，合并某集实际看过的媒体区间，覆盖达该集时长 90% 才计入。跳到片尾不会填补跳过的区间。获得资格登记为一次业务事件，个人起始权重 ×1.00。用来达初始资格的观看仅累计资格，成为合格者后的**下一段**有效样本才开始积累阶段任务。当前没有资格领取广告。现金池时长按实际前台耗时累计，重复看过的区间可以计入时长，单集覆盖和有效集数仍去重。

| 页状态 | 显示 | 主按钮行为 |
| --- | --- | --- |
| 未解锁 | 资格进度、剩余集数、锁定的任务预览、奖池和倒计时 | Continue Watching |
| 参与中 | 本人倍率、预计现金、六类任务中适用的条目、组进度和可领取状态 | Continue Watching，任务各自 Claim |
| 有可领旧期现金 | 冻结后的本期奖励、“This event has ended”遮罩 | Claim Cash Reward。有效入账后显示现金回执 |
| 无资格或计算结果为 0 的过期 | 旧期标记为已处理，下一期可继续 | 按当前期重载 |

Continue Watching 优先续播最近观看的剧和集号，缺失时用本地缓存首页第一部或在线首页第一部，从第 1 集开始。仍无目标或市场/配置失效时不导航。存在待领旧奖期间会维持结算页，`activePeriod` 拒绝下一期累计，领完再按当天进入匹配的期次，中间错过的有效行为没有回补。领奖入账到关闭回执期间页面保留上一期显示，再刷新。 [现金池仓库](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/CashPoolRepository.kt) · [现金池页面](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/tasks/CashPoolScreen.kt) · [路由及领奖](../../app/src/main/java/com/kineticafeel/shortdrama/ui/MainScreen.kt) · [Figma 未解锁][fig-pool-locked] · [Figma 参与中与结算相邻画板][fig-pool-active]

### 5.2 六类阶段任务

| 任务键 | 目标 | 单组权重 | 单组基础金币 | 每日金币组上限 | 计数来源 |
| --- | ---: | ---: | ---: | ---: | --- |
| `cash_pool_watch_time` | 有效播放 15 分钟 | +0.10 | 2,000 | 4 | 获资格后的实际有效前台时长；在线分组单位为毫秒 |
| `cash_pool_watch_episodes` | 新增有效 10 集 | +0.10 | 2,000 | 3 | 获资格后新达到单集覆盖 90% 的集 |
| `cash_pool_full_drama` | 完整追完 1 部 | +0.30 | 5,000 | 1 | 本期合格集数覆盖该剧总集数，每期同一剧幂等一次 |
| `cash_pool_check_in` | 普通签到 1 次 | +0.02 | 1,000 | 1 | 普通签到基础金币提交后，同日本活动签到任务一次 |
| `cash_pool_ring_claim` | 圆环成功领 10 次 | +0.01 | 1,000 | 不限（null） | 圆环基础金币真实入账，双倍不计数 |
| `cash_pool_box_claim` | 宝箱成功开 5 次 | +0.01 | 1,000 | 不限（null） | 宝箱基础金币真实入账，双倍不计数 |

- **分组**。同一期内未满组的进度可跨日。每种任务同时只累计至一轮待领，达标时清进度，领取前发生的多余行为不结转下一轮。用已经成功入账的普通奖励 ID 做签到、圆环和宝箱计数幂等。广告没完成且基础没到账时不加这些次数。
- **额度**。有限次数任务在组达标时记录是否有金币资格，领取时再次按实际领取日判断金币额度。已标记有金币资格的未领组可在本期后续日出现，但仍受领取日上限。当日达到金币上限后可形成仅倍率轮次，超额轮次只在达标当天可领取。当日有待领轮次时冻结后续累计。签到当日领取后隐藏，其他有限额任务仍可继续显示倍率和进度。
- **两类领取**。有金币的活动奖励走通用插屏并发币，广告返回后复核期次、轮次、金额和业务门禁。倍率组可直接提交。金额、领取轮次、每日金币组数（有适用上限时）、增加权重在同事务写入。权重在**领取成功**时增加，双倍只追加原金币，未领权重不进入最终奖金。阶段领奖与结算领奖均检查当下活动是否有效。
- **期末边界**。新样本跨零点按经过时间拆分并分配播放区间。期末任务进度清归期次；广告结束时已跨期的阶段快照会被拒绝。完剧依赖当次播放可见的总集数与期内覆盖记录，内容增补和总集数变化需要单独定义业务口径。 [现金池数据结构和待领查询](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/CashPoolDao.kt) · [阶段流程](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/CashPoolRepository.kt) · [覆盖与公式](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/CashPoolProgress.kt)

### 5.3 奖池、模拟参与人数和最终奖金

包内为 US 5,000 USD、BR 25,000 BRL、ID 5,000,000 IDR。模拟参与者每日以期次 ID 与日索引作种子，从当天区间抽一个稳定的整数。人均权重固定 1；本人达标后参与人数 +1，分母实际按本人**权重**增加。人数仅为本地模拟。同一期不同日取该日总数，重复刷新不新增。代码在区间不足指定天数时沿用最后一组。

| 期内第几天 | D1 | D2 | D3 | D4 | D5 | D6 | D7 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 虚拟人数下限 | 3 | 40 | 100 | 200 | 400 | 800 | 1,500 |
| 虚拟人数上限 | 20 | 80 | 150 | 300 | 600 | 1,000 | 2,000 |

预计金额用 `奖池 × 本人已领取后的总权重 ÷（当日模拟人数 + 本人权重）`，按本币最小位向下取整。比如 US 奖池 5,000，最后一天正好 1,500 名模拟用户、本人权重 1.00，结算 `5,000 / 1,501 = $3.33`。实际冻结用最后一日人数，即使到更晚才打开旧期，也不拿新一天的数据回算。未达资格或舍入为零时，期末无可领现金。冻结只保存可领取的本币奖金，现金交易发生在手动 Claim。提交成功写 `cash_pool:<periodId>:prize`，同事务将期次标记已领。奖池大额展示从五位开始缩写，七位可显示 M。 [V6 奖池公式][v6] · [现金活动格式化](../../app/src/main/java/com/kineticafeel/shortdrama/ui/components/RewardClaimFlow.kt)

## 6. §5.6 OkSpin 互动广告

### 6.1 入口及 WebView 交互

- 金钱总开关、互动广告开关、当前市场有有效 HTTPS 列表模板且正 eCPM 才显示 Play & Earn。缺任一条件即不可创建会话。US/BR/ID 默认有效，其他市场可按 `interactive_ad_url_<市场>`、`interactive_ad_ecpm_<市场>` 配齐。
- 创建时快照市场、有效链接、币额、日限额、eCPM、语言和 30 秒门槛。查询模板支持 `{gaid}`、`{custom_iser_id}` 与 `{custom_user_id}`，仅在广告同意允许且对应占位符存在时读取对应标识，可用值缺失时填空。入口匹配本地市场和会话状态；价格/额度使用开始时快照，返回时复核市场及开关。
- WebView 列表首次可见后开始计算有效时长。窗口焦点、显示状态和 Activity RESUMED 都满足时才累计，使用单调时钟。系统切后台或失焦暂停，回前台接续。列表到落地页在同一个 WebView 会话里继续计时。首次列表可见之后，计时以宿主可见为准，缺少实际开始游戏、有效点击或 H5 内部暂停的信息。
- 工具栏返回、系统返回及供应商关闭动作共用回退：落地页优先回列表；有保存的原页面历史则跳回，对不上再重载列表；在列表再次返回才进入退出流程。列表错误提供 Retry，落地页主文档错误返回列表并提示链接不可用。主页面与资源错误有不同处理，资源错误用于调试。
- 已打开列表、距 30 秒仍差时长且今天还有额度时，退出前弹出剩余秒数和金币，Keep playing 恢复计时，Exit 结束会话。退出提醒/查询额度期间不计时。已经满时长、从未载入列表、查额度异常或今天没有额度时直接返回。离开页面时清通道回调、停止加载、从容器移除并 destroy，生命周期及焦点监听器也会解绑。
- 代码中有 origin-only 的诊断方法，另有原始导航 URL 的调试日志调用。URL 可能包含替换后的广告标识，日志落地范围和该标识是否保留需运行时核实。 [OkSpinWebScreen](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/tasks/OkSpinWebScreen.kt) · [导航动作](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/tasks/OkSpinWebAction.kt) · [GlowDrama iOS 交互参考][glow]

### 6.2 日额度、金币、广告收益与投递

返回结算以当天设备本地日计数，默认成功发奖最多 5 次。统计数据库中 `interactive_ad` 基础奖励，双倍不占额度。日计数不按市场过滤；换市场不能单独再领 5 次。跨午夜开始/返回的会话快照金额不变，但占返回那一天的额度。

| 状态 | 当前反馈与交易结果 |
| --- | --- |
| 列表从未成功显示 | `launch_fail`，无金币。加载失败页本身提供 Retry |
| 时长不足，且有额度 | 用户可在提示中继续。选择退出仍不足，返回后提示 Play longer，日志结果 `insufficient_play_time` |
| 时长不足，且额度已满 | 可直接退出，无短时/日限 Toast，事件仍为 `insufficient_play_time` |
| 满时长，已到日额度 | 返回后显示 Daily reward limit reached，无新增奖励或收益 |
| 满时长且有额度 | 入账 1,000 金币（包内默认），展示金币回执，可后续双倍 |
| 市场或活动变化 | 返回时不可结算，列表曾成功显示时提示活动不可用。重复结束回调不结算也不重复发终态事件 |

成功结算的同一事务写入金币、`eCPM / 1,000` 的单次广告收益和 `okspin_payout` 队列。默认 eCPM 5 代表每次收益 0.005 USD，即 5,000 微美元，和用户得到的 1,000 金币是两笔不同口径。收益模式会影响提现中的广告收益门槛；该收益没有直接进入现金余额。

收益队列使用会话奖励 ID，带原市场和语言。启动与会话结算可唤醒队列，先处理旧队列中已有待发送事件，再读 OkSpin。发送前持久化 inFlight，429 按 Retry-After 或退避继续；普通网络、超时或业务错误不重试。恢复时若已标 inFlight 而结果不明，跳过自动重发，避免重复上报但可能遗漏未到达服务端的收益。客户端入账与服务端投递需分开对账。 [OkSpinRepository](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/OkSpinRepository.kt) · [OkSpinTimer](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/OkSpinTimer.kt) · [收益队列](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/withdraw/PayoutReportDelivery.kt)

## 7. §5.7 与 §9 在线参数、配置回退

| Firebase 键 | 范围、校验与默认 |
| --- | --- |
| `coin_base_reward_config` | 正整数金币。三类累计任务奖金数组与包内档数一致。允许旧对象数组并只取 coins，缓存统一写数字数组。签到数组长度与旧签到天序一致 |
| `coin_reward_doubling_enabled` | true，控制当前回执和合格历史的双倍入口 |
| `coin_exchange_min_coins` | 正整数，默认 20,000，生效门槛向上对齐整百 |
| `coin_exchange_ecpm_by_market` | 正小数 USD/千次，缺市场按 1，起兑值与分成组合须能在微单位账本表示 |
| `coin_exchange_user_share_ratio` | 默认 1.0，(0, 1]，起兑时最小入账校验 |
| `exchange_bonus_spin_enabled`、`exchange_bonus_spin_prizes_by_market` | true；市场有有效奖项才开放；本币正数与权重 0–100，每组至少一项正权重；显式市场 null 移除 |
| `cash_prize_pool_event_enabled`、`cash_prize_pool_config` | true；市场有正本币奖池才开放；资格集数、初始权重、任务分组、日金币组上限、阶段权重/金币、模拟人数上下限可配。显式 null 移除市场奖池；任务日上限 null 为不限 |
| `interactive_ad_entry_enabled`、`interactive_ad_url_<市场>` | true，市场须有链接及 eCPM；HTTPS 有效模板；显式空字符串关闭该市场 |
| `interactive_ad_reward_coins`、`interactive_ad_daily_reward_limit` | 正整数，默认 1,000、5 |
| `interactive_ad_ecpm_<市场>` | 正小数 USD/千次；US/BR/ID 各 5 |

包配置 + 最近一次合法远端覆盖先构建启动快照，等 Firebase 就绪后异步刷新。只读取 Firebase 已激活的远端键。各字段顺序为 **已激活且合法 → 已验证缓存 → 包内**，完整数组通过校验才替换。缺项/非法域回退，不把线上坏值覆盖掉上次缓存。部分值支持明确关闭，如布尔 false、适用的市场 null 和 OkSpin URL 空字符串。缓存只落合法覆盖字段。写盘失败会记录告警，本进程仍发布本次解析成功的快照，下次离线启动可能回到旧缓存。市场对象字段归一化大小写。

包内 `reward_config.json` 仍定义宝箱 20 次/60 秒、圆环 30 秒、旧签到天序。现金池开始日、7 天周期、90% 有效覆盖、兑换步长 100、转盘日发放 3、OkSpin 时长 30 秒均由代码固定。现金池资格集数默认 3，允许在线覆盖。旧 `withdraw_config` 的提现档位与阈值继续参与判定，真实支付服务 Tier ID 和请求金额由打包 payout 配置决定；旧在线配置中的 payout US/BR 的 ID 和金额不会覆盖服务配置。

本次配置核对使用包内值和源码，实际 Firebase 项目激活值需在目标环境查看。 [配置解析器](../../app/src/main/java/com/kineticafeel/shortdrama/config/CoinEconomyConfigResolver.kt) · [启动与缓存管理](../../app/src/main/java/com/kineticafeel/shortdrama/config/CoinEconomyConfigManager.kt) · [在线参数说明](../online-parameters.html)

## 8. §6 奖励历史与提现记录

Tasks 顶栏和 Withdraw 右上角进入同一路由。Tasks 默认选 Rewards，Withdraw 默认选 Withdrawals。Figma 两个画板顶部写 Withdrawal Records，代码使用 Reward History；两页的底层数据不同。

| 分页或字段 | 当前实现 |
| --- | --- |
| Rewards | 订阅 `reward_entry` 流水，按设备本地时区月分组，倒序展示，同时间用流水 ID 排序。月标题按应用语言显示，多年时补年份 |
| 金币和现金 | 左侧以图标、正负号区分资产变动。金币用整数，现金用发生时的本币金额和币种。市场切换不重算旧交易金额 |
| 来源 | `coin_exchange` 映射 Exchange，提现支出/退款映射 Withdrawals，圆环映射 Watch Reward，签到映射 Check-in Reward，普通任务/活动金币映射 Task Reward，宝箱映射 Treasure Chest，OkSpin 映射 Game Reward，新人映射 Welcome Bonus，转盘现金映射 Bonus Cash Spin，现金池现金映射活动名，未分类映射 Official Bonus |
| 双倍 | 过滤追加流水，用 `baseGrantId` 聚合到原基础行。显示基础 + 追加合计，保留原始领取时间。未双倍且仍符合资格时显示补领按钮 |
| 兑换 | 金币负流水与现金正流水都是基础流水，Rewards 可见同一 Exchange 来源下的两种资产变动。兑换资格本身无单独收支行 |
| 提现 | Withdrawals 订阅订单，保留状态、币种、金额、记录日期和适用的姓名更正等流程。Rewards 可另看到同订单的现金负扣减及正退款 |
| 空态与范围 | 两个分页各有空态。数据为设备本地，当前未接服务端跨设备历史，也未分页加载全量流水 |

[奖励流水呈现](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/withdraw/RewardHistory.kt) · [奖励和提现双分页](../../app/src/main/java/com/kineticafeel/shortdrama/ui/screens/withdraw/WithdrawRecordsScreen.kt) · [Figma 奖励及相邻提现画板][fig-history]

## 9. §10 埋点、收益和支付

### 9.1 事件与代码触发

| 事件 | 当前代码触发和参数 |
| --- | --- |
| `reward_claim` | 业务奖励实际入账后上报，基础和追加各一条。`reward_source`、`currency`、`amount`、`balance_after`、`with_ad`、`grant_id`、`claim_stage`，按适用来源附 `task_id`、`task_target_count`、`base_grant_id`、`source`、`exchange_id`、`spin_id`、`activity_period_id`、`pool_multiplier`、`ad_session_id` |
| `reward_double_click` | 满足初始资格并发起广告请求前上报，带 `base_grant_id`，入口为 `reward_dialog` 或 `reward_history` |
| `coin_exchange_click` / `coin_exchange_result` | 同一 `exchange_id`。点击事件在结果确定后与结果一并异步调度，连点被挡时不记。结果为 `blocked`、`success` 或 `fail`；成功带扣前余额、门槛、扣币、本币、eCPM、分成，市场变化分支仅有日志 |
| `exchange_spin_opportunity_grant` | 真实发资格入库后，带 `exchange_id` |
| `exchange_spin_ad_click` | 时间和资格门禁通过后、请求激励前，带 `exchange_id` |
| `lottery_spin` | 新转盘现金已入账后，`source=coin_exchange`、`result=win`，带本币奖额、币种、兑换和转盘 ID。旧签到轮盘继续沿用自己的上报 |
| `cash_prize_pool_qualified` | 本期资格首次达标，带 `activity_period_id` |
| `page_show` | 现金池页在前台首次加载有效状态，`page_name=cash_prize_pool`，带期次和 `not_qualified / in_progress / claimable`。同一次前台停留内持续刷新不重复 |
| `reward_action_click` | 确实领到现金池现金后上报，`action=cash_prize_pool_claim` 加期次。埋点表描述为请求被接受，失败请求在当前实现不计 |
| `interactive_ad_entry_show` | Tasks 前台、入口可见且无页面覆盖时，每次前台停留最多一次 |
| `interactive_ad_entry_click` | 新建有效会话后，带 `ad_session_id` |
| `interactive_ad_session_result` | 返回结算后的终态，有效时长 `play_duration_ms` 仅在列表曾显示时填。不可用与重复无 BI 终态值，创建会话之前失败也无会话 ID |

核对了飞书五个分表的事件和主要字段。埋点表部分列位于横向画布之外，字段枚举和真实回执仍需联调。曝光、广告完成、任务达到进度和余额交易具有不同计数口径。只加倍率的现金池任务没有金币入账事件；OkSpin 不填 SDK 插屏的 `with_ad`。 [埋点方案][analytics] · [事件入口](../../app/src/main/java/com/kineticafeel/shortdrama/analytics/ReelPerksAnalytics.kt) · [入账字段](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/RewardWallet.kt)

### 9.2 收益折扣

提交 `99a63b0` 调换 Firebase 收益折扣的**配置键**。优先 `rev_rate_fir`，只有缺失或空白才回退 `rev_rate_fire`；主键存在且非空但非法时跳过折扣事件。原收入事件仍先报，追加折扣事件名仍为 `rev_rate`。Adjust 的系数继续使用 `rev_rate_adj`。历史迁移文档给出的主备顺序属于其当时的实现。 [Firebase Reporter](../../metrics/src/main/java/net/corekit/metrics/revenue/FirebaseRevenueReporter.kt) · [收益折扣解析](../../metrics/src/main/java/net/corekit/metrics/revenue/RevenueDiscount.kt)

### 9.3 提现、扣费与退款

- Discover、Tasks、Profile、现金回执和提现余额展示共用微美元账本及本币向下取整的格式化规则。配置中已有的市场固定提现档价仍属于档位展示/请求逻辑，不能从显示的本币字符串反推扣款。
- 提现订单金额继续以 USD 分保存，实际扣减乘 10,000 转微美元。余额资格仍按现行提现档判断，DAO 在事务内保存实际现金扣减、适用广告收益扣减、消耗的观看进度和订单。`settlementKey` 可重放同一订单，唯一索引与事务防重复扣。一笔实际现金扣减对应一笔负流水，保留原币种快照。
- 适用的印尼实名出款姓名不符退款按原订单实际扣减快照返还现金和广告收益，恢复对应观看进度及适用抽奖权益；退款标记与流水防重。已入账订单遇到迟到的适用姓名错误不逆转。一般提现失败的退款与否继续服从原订单业务规则。 [提现 DAO](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/EconomyDao.kt) · [提现仓库](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/WithdrawalRepository.kt) · [余额存储](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/BalanceStore.kt)

## 10. 数据、资源和影响范围

### 10.1 内容库与经济库的升级风险

基线已有 `short_drama.db` 和 `short_drama_economy.db`，均为 version 6。当前基线差异把**两个同名 Room 数据库都重设为 version 1，并删除迁移注册**。内容库仍包含播放进度、剧状态、收藏/点赞和互动、搜索、推荐历史。经济库把现金余额和提现扣减/退款改为微单位，增加奖励流水、金币、转盘资格、宝箱和圆环、新现金池与 OkSpin 表。首装由 Room 建表。源码没有旧版余额分转微单位、旧奖励/签到/提现状态回填或旧库新版兼容路径。

覆盖安装到同名旧库时，Room 按已有版本和 schema 检查。已有高版本且无降级路径时可能在首次打开数据库失败。已有 v1 且 schema 不同，也可能触发身份校验失败。比较基点能证明**实现存在旧库兼容缺口**，无法单凭 Git 判断哪份数据库已发给用户。按实际分发的 1.0.0 或测试基线核对数据库文件名、user_version、Room identity hash、关键行数及数据。当前 Python 验证以新建库 SQL 为对象。分支删除了旧播放迁移测试。第 8 项报告中已测的 v2→v6 保留结果不适用于当前 HEAD。 [内容库](../../app/src/main/java/com/kineticafeel/shortdrama/data/db/AppDatabase.kt) · [经济库](../../app/src/main/java/com/kineticafeel/shortdrama/data/economy/EconomyDatabase.kt) · [首装 schema 测试](../../app/src/test/python/test_first_install_schema.py)

### 10.2 UI 资源与多语言

新增金币、现金、活动、账单和回执素材，主要为 32 个 Nodpi 位图。Wallet 和 Cash Pool 字符串各覆盖默认目录和 31 个语言限定目录。现金池追剧文案使用复数资源，签到/观看/时长文案按对应参数本地化；普通任务保留 JSON 多语言规则，缺项回退英文。金额对齐市场币种本地化，日期月份和金币整数跟随应用语言。视觉回归关注 Figma 尺寸、窄屏、长译文、RTL、币种符号和小金额换行。开发期间曾临时切换 Dev 测试包名及对应 Google services 注册，后续提交恢复为比较基点值。当前两文件相对比较基点无净变更。 [钱包文案](../../app/src/main/res/values/wallet_strings.xml) · [现金池文案](../../app/src/main/res/values/cash_pool_strings.xml) · [现金池资源测试](../../app/src/test/python/test_cash_pool_task_strings.py)

### 10.3 受影响的实现和回归联动

| 范围 | 主要联动 |
| --- | --- |
| 播放与内容 | For U 与详情复用有效播放采样、圆环、现金池覆盖。切集修复继而影响广告归属、历史位置和续播 |
| 任务与账户 | Discover/Tasks/Profile/Withdraw 共享余额。首次奖励、通知/悬浮权限、签到提醒、七日循环、两套轮盘各有入口和达标条件 |
| 广告 | 硬需真实插屏、普通插屏兜底、双倍/转盘激励回调、全局钱包互斥锁、SDK 广告位/填充和冷/热启动互相影响 |
| 交易与账户 | 金币、现金、广告收益三套数字。Reward History、提现额度、旧卸载补差、订单退款和统计共同读取 |
| 配置/市场 | 启动缓存、配置更新、旧 JSON 兼容、地区／语言映射、在途广告和活动快照 |
| 生命周期/性能 | OkSpin 退出/重开/销毁、窗口焦点、底部 Tab/覆盖层，播放采样与活动页周期查询，长期流水全量订阅 |
| 发布 | 两库升级、Dev 测试应用 ID、非 prod 混淆、实际 Firebase 激活值、支付与收益回执 |

### 10.4 提交追溯

| 提交 | 对当前行为的影响 |
| --- | --- |
| `bf04923` | 非第 8 项的主体实现，包括双钱包、基础金币、兑换/双倍/转盘、现金池、OkSpin、记录、经济配置和数据库首装 |
| `86199ff` | 连续跳集修复，校正换源和已加载集号，异步写回保留正确的集号和时间 |
| `dc45b2e`、`392a35f` | 首页和提现现金精度对齐，继续调整到账回执、转盘状态和 Tasks 档位/授权领取 |
| `99a63b0` | Firebase 收益折扣优先读取 rev_rate_fir |
| `35f0a3e` | 双倍和兑换转盘改用 SDK 默认激励入口，去除独立广告位 |
| `979ae76` | 现金池任务文案单复数修正，Dev 增加金币余额调整 |
| `b1c3e3b`、`15ff28b` | 临时调整和恢复 Dev 应用 ID / Google services，无最终配置差异；后者同时改 OkSpin 展示 |
| `2a4680d`、`b684669` | OkSpin 导航、列表及落地页交互和展示修复 |
| `8d2c09b` | 现金池改为轮次、按日金币上限及旧期待领规则 |
| `665f324` | WebView 回调/监听器解绑、停止加载和销毁，计时可见性修正 |
| `b0a4192` | 兑换提交和转盘时间校验解耦，未满足转盘资格时仍能兑换，补齐交易和回执顺序 |
| `f97e4cf` | Dev 面板明确标注金币余额、现金余额，方便分别调试两种资产 |

## 11. 冲突、缺口和待确认边界

| 编号 | 资料或实现差异 | 当前行为和确认点 |
| --- | --- | --- |
| C01 | Figma Tasks/Profile 标 Min. 1,000 coins，V6 §1、§5.2 口径及包内为 20,000；V6 转盘流程开头还写“满 1,000 金币” | 代码默认 20,000，界面读取生效门槛。确认唯一起兑值，尤其要对照在线值 |
| C02 | 需求允许整百，V6 写“默认兑换全部可用金币”，另提“选定金币”及不足引导继续看剧 | 当前按全部整百余额即时兑换，只有不足 Toast，未提供部分兑换、二次确认和跳转看剧引导。确认选额能力是否在本期 |
| C03 | V6 转盘段写激励完成才获得机会、占用日额，PRD 写兑完就有抽奖资格 | 当前兑换时即发机会并占当天发放额度，广告完成才用掉机会。取消三个已发机会也无法取得第四个。确认 BI 的发放、完成和使用三种口径 |
| C04 | PRD 圆环示意参考 1,500，V6 与包内为 1,000 | 验收按生效配置，确认需求示例是否过时。V6 独立激励发 1,000 的入口当前未接 Tasks |
| C05 | 需求写奖励来源于广告，V6 描述普通奖励无填充照发、连续领奖免排队 | 代码按奖励来源决定硬需插屏与普通兜底，每次后续点击仍可能再请求插屏。批量达标后是否限一条费控广告待定 |
| C06 | 需求/UI/埋点有期末手动 Claim，V6 完整流程最后写“个人瓜分奖金自动到账” | 当前到期冻结，手动 Claim 才入账。若定为自动，回执、未打开 App、发奖时点及埋点需同步 |
| C07 | PRD 期末结算、开启新期，未定义旧期失领奖励 | 有未领旧期现金时下一期进度完全暂停，且没有待领取截止日。确认是否接受阻塞、是否允许多期并存及补发被跳过的新期进度 |
| C08 | PRD 写达到每日领取次数上限后隐藏任务；V6 写金币达到上限后仍做倍率 | 当前签到达标领奖后隐藏。其他任务仍展示且可生成仅倍率轮次；每任务最多一轮待领，超额轮次不跨日。确认只隐藏金币、隐藏整行、还是保留纯倍率 |
| C09 | V6 一段写自动增加倍率，另处写任务奖励领取；达标日资格与日限额文字容易理解为同一时点 | 当前只有手动领取增加权重。金币档在达标和领取日分别判断；已有待领会停止该任务累计，用户过期未领则无倍率。确认多组累计与跨日领奖的期望 |
| C10 | V6 “真实奖池”或画板人数看像服务端数据，规则说明为离线模拟 | 实现使用本地市场奖池与模拟人数，展示人数和奖金分母含义不同。实际预算及公开文案待产品确认 |
| C11 | ReelPerks OkSpin 5 次/返回提示，引用 iOS 方案 999 次/100 金币/上限后关闭入口 | 当前为 5 次、1,000 金币且卡片保留，满时长返回才提示日限额；卡片没有显示剩余领奖次数。确认是隐藏、置灰、还是仍允许玩 |
| C12 | PRD 写“游玩 30 秒”，未定义游戏状态、供应方开始事件或服务器计时 | 当前从首次列表可见按原生 WebView 前台累计，列表或落地页均可贡献，无游戏验证。需和供应商对齐真实计量、退出流程及重开/进程回收是否应恢复 |
| C13 | 需求只写当地日，未定义旅行、系统改时区、换市场与服务端日边界 | 转盘/OkSpin/签到/宝箱使用设备本地日，现金池使用期次快照时区。转盘和 OkSpin 日配额不按市场分桶，使用资格与入口按市场。确认政策期望 |
| C14 | 两位小数需求与市场货币精度不同，历史来源和设计示例也不完全相同 | IDR 零位显示，交易历史保留原市场。Figma 有 InviteReward、Withdrawal Deduction 等例文，仓库有通用来源映射，无邀请奖励新增路径 |
| C15 | 双倍资格未定义有效期和广告后中断的补偿 | 当前普通历史未见到期条件，随开关可用性恢复。活动来源受当前同市场门控，进程死亡后无完成广告未入账的补领凭证 |
| C16 | 第 8 项记录 v2→v6 已验证，当前同名 Room 两库均回到 v1 | 必须按实际旧包走覆盖升级；若发版渠道已存在旧库，应验证兼容路径 |
| C17 | 埋点表以实际点击/播放为时机，代码的部分事件晚于点击或不覆盖失败 | 兑换点击与结果异步成对调度，现金池点击事件在成功提交后报，OkSpin 创建失败或活动失效不会生成带会话 ID 的终态。确认 BI 分母和掉单口径 |
| C18 | 需求未定义追完整部短剧的总集数快照与更新规则 | 本期看过的合格集数对齐播放时拿到的总集数；缺集、增补与资格达标同一集完结等要用内容接口真实样本验证 |

## 12. 验收矩阵与本次验证状态

| 编号 | 复现输入 | 要核对的结果 |
| --- | --- | --- |
| A01 | 选各奖励来源，分别用可展示、无填充、关闭广告位、激励未完成与重复返回 | 基础/双倍金额和流水、广告硬要求、业务进度、当前市场一致 |
| A02 | 19,750、20,000、21,250 金币，门槛非整百，两个市场和汇率尾数 | 提示差额、实际扣币、余额和本币精度、快速连点、无广告兑换、换市场 |
| A03 | 连续兑换至少 4 次，盘前无网、广告取消、跨零点和换市场 | 每日发资格上限、用与未用、倒计时、现金只入一次 |
| A04 | 同一集回看和跳播；3 集刚达 90%；第四集；前后台、PiP、跨活动日 | 圆环单轮、资格去重、有效时长、普通观看计数差异 |
| A05 | 现金池六任务逐条操作，时长第 5 组，同一待领轮次继续看，签到跨日 | 上限后纯倍率、达标日/领取日币额、未领取冻结、跨日进度、双倍不增权重 |
| A06 | 本期结束、待领/已领/无资格，改线上规则、切市场和时区 | 期末奖金冻结、真实入账和新期恢复、旧奖阻塞 |
| A07 | OkSpin 未载入、少于、恰好及超过 30 秒、已满 5、后台/失焦、落地页失败、日界线 | 列表回退、时长暂停、额度提示、每会话一次金币/收益及队列，返回释放 WebView |
| A08 | 冷启离线、合法/非法/缺失远端、显式 false/空 URL、数组格式变化 | 字段回退，缓存重启，市场闭合，暂停期间的配置快照 |
| A09 | 各入口记录页、初始空态、双倍完成、提现退款、换语言市场 | 分页默认、历史项目和单位、排序与格式、金币和现金两条兑换流水、提现扣款和正退款 |
| A10 | 已分发旧非 prod 包存入余额、提现、播放等数据，覆盖安装当前包 | 两库身份和版本、余额精度、进度、订单、历史/收藏及错误路径 |
| A11 | 开启混淆的非 prod 测试包，选择目标市场测试广告与服务 | 检查运行时 JSON/反射和资源、广告真实填充、支付真回执、Firebase/Adjust/BI、429 退避和终态 |
| A12 | 375 设计宽度、窄屏、RTL、长译文；快切集、字幕刷新和 OkSpin 多次返回 | UI 可达、Figma 状态、无截字，媒体与进度对应、生命周期资源释放 |

分支含金币配置、钱包幂等和转盘、现金池覆盖和快照、签到/授权、OkSpin 计时与导航、提现退款和历史、收益投递、文案及首装 SQL 的单测。建议先运行 `./gradlew :app:compileDevDebugKotlin :app:testDevDebugUnitTest :push:testDebugUnitTest :metrics:testDevDebugUnitTest`，再运行 `python3 -B -m unittest discover -s app/src/test/python -v`。设备验收使用已启动并可连接的模拟器或手机，测试构建只使用非 prod。运行时 JSON 解析或反射受影响时，另用开启混淆的非 prod 包验证受影响路径。

本次报告核对范围为 PRD、V6、Figma 关键画板、埋点表可见内容和当前 Git 实现。未运行应用构建、设备、广告填充、线上配置、支付或埋点回执。旧迁移测试成果与当前源码差异的具体限制见 §10.1。

[prd]: https://pic6ktmsyi.feishu.cn/wiki/Lr5Zw88jbiDgiTkgedDcNncLn7b
[v6]: https://pic6ktmsyi.feishu.cn/wiki/SxAkwE1lTig6BPkN8qecIpIjnyb
[analytics]: https://pic6ktmsyi.feishu.cn/wiki/PEhQwXRE7i2kRHkDsGpcbUpnn6c
[figma]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=2-2
[fig-tasks-a]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=386-1146
[fig-tasks-b]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=386-1426
[fig-foru]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1388
[fig-player]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1314
[fig-profile]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1182
[fig-spin]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=327-72
[fig-pool-locked]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=343-119
[fig-pool-active]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=343-234
[fig-history]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=253-2868
[fig-newuser]: https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=387-1741
[glow]: https://pic6ktmsyi.feishu.cn/wiki/MailwmaksidgYlkJrvsckjrCnwb
