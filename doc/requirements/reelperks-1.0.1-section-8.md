# ReelPerks 1.0.1 第 8 点迁移

状态：待验证。源码截止于本地 Short Drama `hotfix/1.0.8.2` 的 `ec9e3e9f`，目标为 ReelPerks `feature/1.0.1`，版本 1.0.1（2）。两库可比基线为 Short Drama `1059038` 和 ReelPerks `e0b432b`。目标原有版本修改、渠道、签名、应用标识、MMUP、提现服务和 CI 配置继续沿用。

- [ReelPerks 第 8 点](https://pic6ktmsyi.feishu.cn/wiki/Lr5Zw88jbiDgiTkgedDcNncLn7b#Yjb8dLs9Qo8f0BxKU97c7A1KnTe)
- [CashDrama 1.0.8 规则](https://pic6ktmsyi.feishu.cn/wiki/FsUUw2i91iAEDukhOj1cB1egnQb)
- [ReelPerks 1.0.1 Figma](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=214-799)
- [浮窗埋点方案](https://pic6ktmsyi.feishu.cn/wiki/Am3OwWAfuiUaYFkqSkUcRXawn9d)
- [收益分流方案](https://pic6ktmsyi.feishu.cn/wiki/SvujwiiVUiCdKVknwx8cGro3nVb)

## 代码迁移清单

| 验收编号 | 源提交与目标入口 | 合并内容和影响 |
| --- | --- | --- |
| 8-A01 | `1059038..ec9e3e9f`，33 个提交、204 个路径 | 按飞书条款及依赖审计源差异。按 ReelPerks 画板适配收藏历史、For U、播放、提现、任务和悬浮。各渠道沿用目标身份与服务。 |
| 8-A02 | `d63a5c1`、`c0426c5`、`63d9b7e`、`dea4bb5`、`cae88ae`，Gradle 和应用 Manifest | 采用终点 Bill `1.0.61_preloading.17`、Core `1.0.15`。沿用已有官方 Chartboost 仓库和 R8 修复。按复核确认沿用源端的全局 HTTP 策略，应用声明允许明文流量，由 ReMax Bill AAR 提供网络安全配置。 |
| 8-A03 | `5d2bd1c`、`6ee5995`，DramaApi、PlaybackRepository、EngagementRepository、AppDatabase、Player、For U | 接入剧集 V2、持久安装标识、按剧收藏、按集点赞和单次有效播放。Playback DB v2 → v6，增量保留历史、进度、旧收藏、旧点赞和搜索。旧收藏回填为本地完成态。 |
| 8-A04 | `bfb6a01`、`22b94af`、`fc706fe`、`0621927`、`5bb3388`、`b70f473`，Saved、History、桌面快捷方式、For U | 沿用 ReelPerks 三列卡片与书签，增加取消、5 秒撤销、历史单集进度和首屏推荐。推荐实际前台播放后持久去重，分页保留 Feed。 |
| 8-A05 | `5f85613`、`7b07245`，AppInitializer、MainActivity | 接入 `cold_splash_enabled`，首次冷启最多等 1.5 秒，保留热启与既有品牌启动画面。 |
| 8-A06 | `ad9c08a`、`b217b41`，浮窗、系统权限、Tasks、通知、PiP 和播放器导航 | 首次按启动顺序引导授权，任务设置返回后以事务记一次奖励。后台按亮屏解锁、最近观看、权限、开关、播放常驻模式及实际 PiP 判定。上报权限、计划、状态、曝光与点击关联字段。 |
| 8-A07 | `65f3026`、`c04743c`、`7c4a949`，WithdrawScreen、MainScreen、提现曝光 | 特殊档新增 ReelPerks 紫色按钮和扫光文案，修正剩余集数和已达标文案。For U 隐藏时隐藏该按钮。提现曝光余额按本币数值上报。 |
| 8-A08 | `5aaf7ca`、`96e708e`、`a5ba112`，印尼钱包、提现服务、记录和退款 | 印尼姓名校验、旧账号补录、姓名不符更正与幂等退款，补齐 114、152。目标已有 `2d4907c` 与源印尼语言修复等效。维持原 Economy Room v6。 |
| 8-A09 | `ec9e3e9f`，AdjustRevenueReporter、FirebaseRevenueReporter | 原始事件先发，随后按渠道参数追加收益。Firebase 使用主键和兼容键的已确认顺序。 |

飞书 CashDrama 第 3 节实验排除 `242d41c` 和 `787b734`。ReelPerks 的余额提示样式、AAB/CI 和运营参数站沿用目标，故排除源 `0f35f01`、`5a4a9d4`、`5558c04`、`d1125a2`。源版本提号 `c0970c1`、`b47c919` 和 `cae88ae` 中的源应用版本排除。以下在截止之后，未纳入迁移：`5db5a66`、`4901491`、`31f4c8f`、`cbbbb49`。

2026-11-30 复核后，确认纳入 `04eb83d` 的新人奖励入账逻辑。Discover 无覆盖页且不处于 PiP 时，奖励在动画落点入账。其他页面、覆盖页或 PiP 中领取直接入账。飞行中离开 Discover 时提前结算，已开始的入账以 `NonCancellable` 完成。ReelPerks 弹窗的关闭行为继续沿用。

## UI 与已确认口径

| 页面和状态 | 设计及对照 |
| --- | --- |
| Saved、History、Likes | [Saved 241:1921](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1921) 的右上书签接移除，5 秒撤销提示用源交互及 ReelPerks 颜色。[History 241:1989](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1989) 的封面显示播放图标、当前集和单集进度，标题下无重复集数。[Likes 241:1837](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1837) 的封面按剧集标签显示角标，标题下显示总集数。共享卡片只从 History 接收观看进度。 |
| For U、Player | 书签和心形接入真实计数。用户确认右侧工具栏、播放详情底部、For U 底部按前一版 [Player 7067:1464](https://www.figma.com/design/dVsTL6ggoDPXVPcEKg856G?node-id=7067-1464) 和 [For U 7067:1538](https://www.figma.com/design/dVsTL6ggoDPXVPcEKg856G?node-id=7067-1538) 对齐。金币和余额相关示例属于其他章节。 |
| 授权、任务与浮窗 | [授权 2:3227](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=2-3227)、[Tasks 2:2723](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=2-2723)、[提醒 241:1817](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1817)。Tasks 两个授权任务使用原稿的[紫色铃铛](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=2-2910)与[紫色叠窗](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=2-2922)，按画板的可见范围处理图片并在 24dp 容器居中。应用名称取渠道资源。用户确认仅在系统 PiP 实际显示时拦截提醒。 |
| 提现 CTA、印尼表单 | [提现 241:1627](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=241-1627)、[空表单 2:4132](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=2-4132)、[填完 2:4066](https://www.figma.com/design/UkTOakZj7EBZG3dMcMlkZ2/?node-id=2-4066)。号码去空格后需为 08 开头的 9–14 位数字，姓名 3–100 字符。姓名更正的按钮和键盘共用提交条件，需实际改动号码或姓名，格式变化视为原信息。 |

Firebase 主键为 `rev_rate_fire`，仅缺失或空值时兼容 `rev_rate_fir`。非空无效值跳过追加。Adjust 使用 `rev_rate_adj`。

## 验收与回归

项目单测使用 `:app:testDevDebugUnitTest :push:testDebugUnitTest :metrics:testDevDebugUnitTest`。先编译 DevDebug 生成 Room 实现，再执行 `python3 -B -m unittest discover -s app/src/test/python -v`。代码和模拟结果与真实服务回执分别计入验收。

| 编号 | 验收条件 | 实际结果 |
| --- | --- | --- |
| 8-A01 | 差异与设计有完整对应，目标版本、渠道、应用标识、签名、MMUP、服务和 CI 保持其配置 | 代码及设计审阅完成。 |
| 8-A02 | 两渠道解析指定 SDK，打包后允许全局 HTTP。正式 APK/AAB 签名及 mapping 有效。实际测试广告覆盖开屏、激励、插屏、原生、无填充 | 本轮用 AAPT2 检查 DevDebug、ProdRelease APK，均声明 `usesCleartextTraffic=true`，引用的 ReMax 网络 XML 均声明 `cleartextTrafficPermitted=true`。ProdRelease APK 签名验证通过，生产 AAB 已重新签名构建并生成独立 mapping。广告填充和实际解析回执待带测试广告位的渠道和设备。 |
| 8-A03 | 有效播放 3 秒、收藏点赞及离线边界通过。真实 Room v2 → v6 保留数据。OMS 签名、计数及互动联调 | 目标 KSP 的 SQLite 测试 10/10。Pixel 9 无清数据覆盖升级，v2→v6，旧剧集状态 1 条和进度 3 条逐字段保留，回填收藏 1 条且未进待上传队列。Economy 两版均 v6，余额、签到、任务记录逐字段保留。签名 OMS GET 经 Cloudflare 返回 403，实网互动与计数仍待联调。 |
| 8-A04 | Saved 撤销、过期、断网、重启。History 展示单集进度和续播。Likes 的封面无播放图标、当前集数或进度条，标题下显示总集数。For U 首屏去重和错误回退 | 自动化覆盖交互队列、进度、推荐、旧数据和回退。上一轮已离线验证 Saved 即时移除和 5 秒内撤销。本轮将同一条已点赞、已观看剧集放入离线模拟器。修复前 Likes 封面有 `EP 2/8` 和进度条，修复后仅标题下显示 `8 EP`。History 封面继续显示 `EP 2/8` 和单集进度。真实推荐和续播待 OMS。 |
| 8-A05 | 首次冷启开关、超时、缺省、升级、后续冷启、无填充和热启 | 单测覆盖参数、1.5 秒上限和首启消耗。Pixel 9 1.0.0 → 1.0.1 冷启动进入首页。真实测试广告配置与回执待联调。 |
| 8-A06 | Tasks 的两个授权图标与设计一致。通知后引导、系统授权和一次性奖励。后台满 30 分钟、亮屏解锁、撤权、PiP、常驻通知、点击续播、冷却及关联埋点 | 本轮在离线模拟器核对两行授权任务、按钮及图标。铃铛和叠窗居中完整显示，图形与 Figma 导出一致。上一轮自动化覆盖权限、计划、播放生命周期、奖励重复及事件参数，Pixel 9 验证授权提示顺序和系统设置入口。调试闹钟展示后关闭冷却约 24 小时，日志包含关联 ID 和 `click_target=close`。真机的长间隔、锁屏、PiP、撤权、后台运行及平台回执待验证。 |
| 8-A07 | 特殊档剩余集数、达标、免看、耗尽和 For U 路由。现有市场提现和每日限额回归 | JVM 通过。断网模拟器选印尼特殊档，显示剩余集数并由 `Lanjut Menonton` 进入 For U，For U 使用本地重试态。 |
| 8-A08 | 印尼三钱包表单字段及真实网关，旧绑定补录、记录更正、状态回查和幂等退款，印尼语言、币种与文案 | 自动化覆盖 3 家钱包 payload、姓名校验、别名、错误和重复退款。Pixel 9 核对印尼语、IDR 和 DANA/OVO/ShopeePay 入口。DANA 空表单 Link 禁用，填入虚构有效号码、姓名后启用。真实提现受理与回查待隔离网关。 |
| 8-A09 | 主备键与边界、原始收益、追加字段及真实回执 | 系数和优先级单测 4/4。真实 Firebase DebugView、Adjust Sandbox、MMUP、提现及本地账本的同曝光核对待测试广告。 |

首轮基线应用 451 项 JVM 测试有一项既有缺译，在本次适配中复用既有 Saved 标题、补齐目标原有提现和 Report 文案，并回归全套资源覆盖。若已升级播放库需要回退，使用保有 v6 schema 兼容性的修复包。

最终单测应用 586 项、推送 79 项、收益 4 项全部通过。SQLite 迁移检查另外 10 项。DevDebug、DevRelease、ProdRelease APK 及 ProdRelease AAB 均可构建。R8 仍输出第三方 SDK 告警，需用测试广告补充运行期回归。

本轮复核重新构建 DevDebug、ProdRelease APK 和 ProdRelease AAB，应用 586 项单测全部通过。

### 2026-11-30 迁移差异复核

本轮对照 `1059038..ec9e3e9f` 与 ReelPerks `feature/1.0.1` 工作区。DevDebug 构建通过，应用 588 项、推送 79 项、收益 4 项、Room 迁移 10 项检查通过。设备检查使用已启动的离线模拟器和虚构数据。

| 验收编号 | 复核结果 |
| --- | --- |
| 8-A01、8-A02 | 恢复 `dea4bb5` 的 Manifest 合并声明，解决 ReMax 和 Kwai 的属性冲突。DevDebug 合并清单与源端的开关一致。静态复核未发现本轮范围内有待迁移的源逻辑。 |
| 8-A05 | 七个启动耗时日志点与源端一致，并恢复冷启和浮窗配置刷新异常的专属警告。离线模拟器确认启动输出决策、SDK 就绪、广告请求、流程结束和进入首页等可达阶段。广告加载回调待填充环境验证。 |
| 8-A06 | 补齐浮窗调试状态、四档延时、精准闹钟入口及冷却清理。模拟器看到四档选项和调试状态，选择 20 秒后状态立即更新，冷却清理按钮可执行。真机的提醒展示与埋点回执仍按原验收条件验证。 |
| 8-A07 | `c04743c` 涉及的巴西葡语文案与源提交逐字一致，占位符一致。 |
| 8-A08 | 在模拟器打开虚构 DANA 姓名失败记录，确认原样回车与纯空格变化均留在表单，改成有效新姓名可保存。规则单测覆盖大小写、Unicode NFC、实际换号和补填姓名。历史订单未存收款姓名，更正时以弹窗回填信息为比较基准。真实网关仍待验证。 |
| 8-A01 · `04eb83d` | Discover、Tasks 领取以及领取后立即切到 Tasks 的本地余额均为单次奖励金额。静态核对确认飞行落点、离开 Discover、直接入账及启动补账共用受 `NonCancellable` 保护的入口。PiP、强制终止进程和数据库写入失败未做设备复现。 |

### 2026-12-01 UI 对齐

| 验收编号 | 本轮口径与验证 |
| --- | --- |
| 8-A04 | 已鉴权抽查开发 V2 列表、Feed、推荐及详情均成功。列表、Feed、推荐样本没有角标字段。详情的 `tags` 样本是 `Romance`、`Revenge` 等题材，缺少设计角标口径。客户端未读取该字段，SQLite 的 `drama_state` 和收藏、互动相关表无标签列，剧集磁盘缓存格式可保存 `Drama.tag`。本轮先完成字段核查。 |
| 8-A04 | History 空态与有记录态统一底色 `#060606` 及 44dp、16sp 中等字重顶栏。离线模拟器两态截图的底色采样和标题位置一致，有记录态保留当前集和单集进度。For U 和播放器右侧操作栏本轮暂缓。 |
| 8-A07 | 特殊档奖励说明补齐信息图标并使用画板短文案。继续观看按钮按画板调整最小高度及前景、底色。离线模拟器核对说明和按钮。 |
| 8-A08 | 印尼两个字段使用统一占位文案。空白和只填号码时按钮为暗紫禁用态，两项有效才亮紫可提交，键盘提交复用相同判断。本轮离线模拟器核对三种状态及按钮可用性，保留此前确认的姓名更正规则。Figma 节点缺少独立的更正状态稿。 |

本轮 DevDebug 构建和 588 项应用单测通过。设备检查在临时离线用户内使用虚构数据，测试后恢复原安装包、用户及网络。留证：[空 History](/tmp/reelperks-ui-adjust/history-empty.png)、[有记录 History](/tmp/reelperks-ui-adjust/history-filled.png)、[提现说明](/tmp/reelperks-ui-adjust/withdraw-detail.png)、[印尼表单空态](/tmp/reelperks-ui-adjust/wallet-empty-detail.png)、[印尼表单有效态](/tmp/reelperks-ui-adjust/wallet-filled.png)。

涉及线上操作的设备步骤需要隔离环境。自动审批拒绝在联网的原模拟器点击取消收藏和打开提现页，原因分别是可能发送带安装标识的收藏变更，以及自动上报余额、收益和使用次数。已在另一台空数据、无有效网络路由的模拟器复验界面，所用剧集、号码和姓名都是虚构数据。

### 播放页布局补充验收

| 验收编号 | 当前工作区验证结果 |
| --- | --- |
| 8-A03、8-A04 | 按前一版 Figma 对齐两页右侧工具栏和底部控件。在已启动的 Pixel 模拟器中，用离线测试用户和本地视频复现并截取调整前后的布局。播放详情轨道到选集入口由约 32dp 收至 15dp，For U 轨道到 Tab 栏由约 22dp 收至 12dp。调整后两页的 More 图标距轨道约 131dp，相邻工具图标中心间距约 70dp。Watch Full 可进入播放详情，选集入口与 More 可打开各自面板。DevDebug 构建和 588 项应用单测通过。在线推荐、广告填充及其他屏幕尺寸待补验。 |

[播放详情截图](/tmp/reelperks-playback-layout/adjusted-player.png) · [For U 截图](/tmp/reelperks-playback-layout/adjusted-foryou.png)

本地留证（临时目录）如下。

- [History 单集进度](/tmp/reelperks-section8/history-1.0.1.png) · [Saved 撤销提示](/tmp/reelperks-section8/isolated-saved-undo.png)
- [应用外悬浮提醒](/tmp/reelperks-section8/isolated-floating-overlay.png)
- [印尼空表单](/tmp/reelperks-section8/isolated-indonesian-wallet-empty.png) · [印尼填完态](/tmp/reelperks-section8/isolated-indonesian-wallet-filled.png) · [提现回到 For U](/tmp/reelperks-section8/isolated-continue-to-foryou.png)
- [Likes 修复前](/tmp/reelperks-section8/followup/likes-baseline.png) · [Likes 修复后](/tmp/reelperks-section8/followup/likes-final.png) · [History 回归](/tmp/reelperks-section8/followup/history-final.png)
- [Tasks 授权图标设计与资源比对](/tmp/reelperks-section8/followup/tasks-figma-resources.png) · [Tasks 修复前](/tmp/reelperks-section8/followup/tasks-permission-baseline.png) · [Tasks 修复后](/tmp/reelperks-section8/followup/tasks-permission-final.png)
