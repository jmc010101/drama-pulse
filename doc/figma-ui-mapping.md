# ReelPerks Figma UI 对应关系

设计来源：Figma 文件 `dVsTL6ggoDPXVPcEKg856G`，画布节点 `7067:106`。

## 已对应并已落地

| Figma 页面/节点 | 项目实现 | 对应内容 |
| --- | --- | --- |
| 首页 `7067:107` | `ui/screens/discover/DiscoverScreen.kt` | 422dp 顶部 Banner、沉浸式顶栏、Trending 标题、三列短剧卡片、分页列表 |
| 首页卡片 `7067:145`、`7067:179` | `ui/components/DramaCard.kt` | 116×150 封面、Hot/New 标签、标题两行、省略号、集数 |
| 首页顶栏 `7067:131` | `DiscoverScreen.kt` `TopBar` | ReelPerks 字标、余额胶囊、搜索按钮 |
| 首页底部 `7067:244` | `ui/components/BottomBar.kt` | 49dp Tab 行、选中紫色、未选中灰色、Tasks 金币图标 |
| 为你推荐 `7067:1538` | `ui/screens/foryou/ForYouScreen.kt` | 推荐列表复用短剧卡片和导航框架 |
| 个人中心 `7067:696` | `ui/screens/profile/ProfileScreen.kt` | 顶部渐变、余额卡、History/Favorites/Likes、语言/反馈/隐私入口 |
| 播放详情 `7067:1464` | `ui/screens/player/PlayerScreen.kt` | 播放器控制层、进度条、集数/清晰度/速度面板 |
| 启动页 `7067:1786` | `ui/screens/splash/SplashScreen.kt` | ReelPerks 启动背景、Logo、品牌资源 |
| 任务 `7067:2812` | `ui/screens/tasks/TasksScreen.kt` | 任务页、签到、宝箱、抽奖及相关弹窗 |
| 提现节点 `7067:2111` 起 | `ui/screens/withdraw/*` | 档位、绑定账号、确认提现、提现记录及国家差异流程 |
| 新人奖励/奖励弹窗 `7067:3552` 起 | `ui/components/NewUserRewardDialog.kt`、`RewardClaimFlow.kt` | 奖励弹窗、飞币动效、领取流程 |

## 暂不改动的内容

- 系统状态栏、电量/Wi‑Fi/时间、iPhone Home Indicator：由 Android 系统窗口控制，设计稿中的静态示意不应复制进业务布局。
- 广告条：代码中的 `NativeAdBar` 是线上配置驱动的动态内容，Figma 基础稿未展示广告；保留动态开关和空状态不占位行为。
- 剧集封面、Banner 和广告素材：运行时由接口/广告 SDK 提供，继续使用现有动态数据源。

## 需要产品确认的范围

- 设计画布还包含举报、卸载、推送权限、提现进度、各国家收款账号等独立状态；项目已有对应页面或弹窗，但这些状态依赖触发条件，不能仅凭静态首页确认是否需要调整。
- Figma 中部分页面使用示例文案（如 `$999.90`、`32 EP`）；项目继续使用真实余额、剧名、集数和本地化字符串。

