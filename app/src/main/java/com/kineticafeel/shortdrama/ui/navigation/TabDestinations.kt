package com.kineticafeel.shortdrama.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.TabConfig
import com.kineticafeel.shortdrama.ui.screens.discover.DiscoverScreen
import com.kineticafeel.shortdrama.ui.screens.foryou.ForYouScreen
import com.kineticafeel.shortdrama.ui.screens.profile.ProfileScreen
import com.kineticafeel.shortdrama.ui.screens.tasks.TasksScreen

/**
 * 切换底部 Tab（按 [TabDestination.key]）。由 MainScreen 提供，任意 Tab 内容可调用
 * 以跳到别的 Tab（如每日任务「去观看」跳到 Discover）。未提供时为 no-op。
 */
val LocalSelectTab = staticCompositionLocalOf<(String) -> Unit> { {} }

/** Discover Tab 的 key，与 [TabRegistry] 注册一致。 */
const val TAB_KEY_DISCOVER = "discover"
const val TAB_KEY_FOR_YOU = "for_you"

/** Tasks Tab 的 key，与 [TabRegistry] 注册一致。 */
const val TAB_KEY_TASKS = "tasks"

/**
 * 一个底部 Tab 对应的页面定义。每个 Tab 的 [content] 都是一个完全独立的页面，
 * 之间互不依赖，可单独维护。
 *
 * @param labelRes      默认文案（国际化资源），未在 JSON 中覆盖时使用。
 * @param labelOverride JSON 配置里显式指定的文案；非空则覆盖 [labelRes]（不参与国际化）。
 * @param unselectedIcon 未选中态专用图标；为空时复用 [icon] 并按未选中态着色。
 * @param selectedIcon  选中态专用图标；为空时复用 [icon] 并按选中态着色。
 */
data class TabDestination(
    val key: String,
    @StringRes val labelRes: Int,
    val labelOverride: String?,
    @DrawableRes val icon: Int,
    @DrawableRes val unselectedIcon: Int? = null,
    @DrawableRes val selectedIcon: Int? = null,
    /** 是否对图标做选中态着色。彩色图标（如金钱图标）需关掉，否则会被染成纯色剪影。 */
    val tintable: Boolean = true,
    /** 选中时是否给图标播放强调动画（弹性冒头 + 轻微摆动）。仅金钱类 Tab 开启，避免全栏抖动。 */
    val animateOnSelect: Boolean = false,
    val content: @Composable () -> Unit,
)

/**
 * 全部可用页面的注册表。新增一个 Tab：在这里注册一个 [TabDestination]，
 * 然后在 assets/app/tab_config.json 里用相同的 key 打开它即可。
 */
object TabRegistry {

    private val all: List<TabDestination> = listOf(
        TabDestination(
            "discover",
            R.string.tab_discover,
            null,
            R.drawable.tab_home_selected,
            unselectedIcon = R.drawable.tab_home_unselected,
            selectedIcon = R.drawable.tab_home_selected,
            tintable = false,
        ) { DiscoverScreen() },
        TabDestination(TAB_KEY_FOR_YOU, R.string.tab_for_you, null, R.drawable.tab_video_unselected,
            unselectedIcon = R.drawable.tab_video_unselected, selectedIcon = R.drawable.tab_video_selected,
            tintable = false) { ForYouScreen() },
        // ReelPerks V1.0.1 的首页和任务画板底栏都显示同一枚金币。
        TabDestination(TAB_KEY_TASKS, R.string.tab_tasks, null, R.drawable.reward_receipt_coin,
            unselectedIcon = R.drawable.reward_receipt_coin, selectedIcon = R.drawable.reward_receipt_coin,
            tintable = false, animateOnSelect = true) { TasksScreen() },
        TabDestination("profile", R.string.tab_profile, null, R.drawable.tab_profile_unselected,
            unselectedIcon = R.drawable.tab_profile_unselected, selectedIcon = R.drawable.tab_profile_selected,
            tintable = false) { ProfileScreen() },
    )

    /**
     * 按 JSON 配置过滤 + 排序，得到最终要展示的 Tab 列表。
     * - enabled = false 的会被隐藏
     * - JSON 中的顺序就是展示顺序
     * - JSON 里配了 title 就作为 [TabDestination.labelOverride] 覆盖国际化默认文案
     */
    fun resolve(configs: List<TabConfig>): List<TabDestination> =
        configs.filter { it.enabled }
            .mapNotNull { cfg ->
                all.firstOrNull { it.key == cfg.key }?.copy(
                    labelOverride = cfg.title.takeIf { title -> title.isNotBlank() },
                )
            }
}
