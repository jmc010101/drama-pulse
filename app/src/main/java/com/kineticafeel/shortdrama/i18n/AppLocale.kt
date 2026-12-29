package com.kineticafeel.shortdrama.i18n

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.rememberCurrencyController
import com.kineticafeel.shortdrama.launcher.LauncherShortcuts
import java.util.Locale

/**
 * App 支持的语言与地区选项。[tag] 用于保存选择，[contentTag] 对应共享翻译资源，
 * [languageName] 和 [countryName] 分别用于菜单主标题和地区副标题，[displayName] 用于个人页摘要。
 */
enum class AppLanguage(
    val tag: String,
    val languageName: String,
    val countryName: String,
    val countryCode: String? = null,
    val contentTag: String = tag,
) {
    ENGLISH("en", "English", "United States", "US"),
    SIMPLIFIED_CHINESE("zh-CN", "简体中文", "默认地区"),
    TRADITIONAL_CHINESE("zh-TW", "繁體中文", "台灣", "TW"),
    JAPANESE("ja", "日本語", "日本", "JP"),
    KOREAN("ko", "한국어", "대한민국", "KR"),
    PORTUGUESE_BR("pt-BR", "Português", "Brasil", "BR"),
    INDONESIAN("id", "Bahasa Indonesia", "Indonesia", "ID"),
    SPANISH("es", "Español", "España", "ES"),
    FILIPINO("fil", "Filipino", "Pilipinas", "PH"),
    HINDI("hi", "हिन्दी", "भारत", "IN"),
    THAI("th", "ไทย", "ประเทศไทย", "TH"),
    VIETNAMESE("vi", "Tiếng Việt", "Việt Nam", "VN"),
    MALAY("ms", "Bahasa Melayu", "Malaysia", "MY"),
    URDU("ur", "اردو", "پاکستان", "PK"),
    BENGALI("bn", "বাংলা", "বাংলাদেশ", "BD"),
    SINHALA("si", "සිංහල", "ශ්‍රී ලංකාව", "LK"),
    KHMER("km", "ខ្មែរ", "កម្ពុជា", "KH"),
    SWAHILI("sw", "Kiswahili", "Kenya", "KE"),
    ARABIC("ar", "العربية", "مصر", "EG"),
    HEBREW("he", "עברית", "ישראל", "IL"),
    GERMAN("de", "Deutsch", "Deutschland", "DE"),
    FRENCH("fr", "Français", "France", "FR"),
    ITALIAN("it", "Italiano", "Italia", "IT"),
    PORTUGUESE_PT("pt-PT", "Português", "Portugal", "PT"),
    DUTCH("nl", "Nederlands", "Nederland", "NL"),
    POLISH("pl", "Polski", "Polska", "PL"),
    RUSSIAN("ru", "Русский", "Россия", "RU"),
    UKRAINIAN("uk", "Українська", "Україна", "UA"),
    ROMANIAN("ro", "Română", "România", "RO"),
    CZECH("cs", "Čeština", "Česko", "CZ"),
    SWEDISH("sv", "Svenska", "Sverige", "SE"),
    TURKISH("tr", "Türkçe", "Türkiye", "TR"),

    // Regional selections share translations but persist distinct market identities.
    ENGLISH_CA("en-CA", "English", "Canada", "CA", "en"),
    ENGLISH_GB("en-GB", "English", "United Kingdom", "GB", "en"),
    ENGLISH_AU("en-AU", "English", "Australia", "AU", "en"),
    ENGLISH_NZ("en-NZ", "English", "New Zealand", "NZ", "en"),
    ENGLISH_SG("en-SG", "English", "Singapore", "SG", "en"),
    ENGLISH_NG("en-NG", "English", "Nigeria", "NG", "en"),
    ENGLISH_GH("en-GH", "English", "Ghana", "GH", "en"),
    ENGLISH_ZA("en-ZA", "English", "South Africa", "ZA", "en"),
    SPANISH_MX("es-MX", "Español", "México", "MX", "es"),
    SPANISH_AR("es-AR", "Español", "Argentina", "AR", "es"),
    SPANISH_CO("es-CO", "Español", "Colombia", "CO", "es"),
    SPANISH_CL("es-CL", "Español", "Chile", "CL", "es"),
    SPANISH_PE("es-PE", "Español", "Perú", "PE", "es"),
    SPANISH_EC("es-EC", "Español", "Ecuador", "EC", "es"),
    SPANISH_DO("es-DO", "Español", "República Dominicana", "DO", "es"),
    TRADITIONAL_CHINESE_HK("zh-HK", "繁體中文", "香港", "HK", "zh-TW"),
    SWAHILI_TZ("sw-TZ", "Kiswahili", "Tanzania", "TZ", "sw"),
    ARABIC_SA("ar-SA", "العربية", "السعودية", "SA", "ar"),
    ARABIC_AE("ar-AE", "العربية", "الإمارات", "AE", "ar"),
    ENGLISH_DEFAULT("en-001", "English", "Other regions", null, "en");

    val displayName: String get() = "$languageName ($countryName)"

    companion object {
        /** 未知 / 空标签回退英语。 */
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: ENGLISH

        /**
         * 按设备 [locale] 匹配到支持的语言（首次冷启动、用户尚未手动切语言时用）：
         * 命中则用对应语言，未命中回退英语；葡语按 BR / PT 区分。
         */
        fun fromDeviceLocale(locale: Locale = Locale.getDefault()): AppLanguage {
            val primary = locale.appLanguageCode
            entries.firstOrNull {
                it.countryCode == locale.country && Locale.forLanguageTag(it.contentTag).appLanguageCode == primary
            }?.let { return it }
            return when (primary) {
                "en" -> if (locale.country.isBlank() || locale.country == "US") ENGLISH else ENGLISH_DEFAULT
                "id" -> INDONESIAN
                "pt" -> if (locale.country == "BR") PORTUGUESE_BR else PORTUGUESE_PT
                "fil" -> FILIPINO
                "he" -> HEBREW
                "ja" -> JAPANESE
                "ko" -> KOREAN
                "zh" -> if (locale.country in setOf("TW", "HK", "MO")) TRADITIONAL_CHINESE else SIMPLIFIED_CHINESE
                else -> entries.firstOrNull { Locale.forLanguageTag(it.contentTag).appLanguageCode == primary } ?: ENGLISH_DEFAULT
            }
        }
    }
}

/** 当前语言。 */
val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.ENGLISH }

/** 切换语言（会持久化并实时刷新整个 UI）。 */
val LocalSetAppLanguage = staticCompositionLocalOf<(AppLanguage) -> Unit> { {} }

private const val PREFS_NAME = "app_settings"
private const val KEY_LANGUAGE = "app_language"

/**
 * 当前生效语言：用户手动切过（已持久化）则以持久化为准；从未切过则按设备语言匹配
 * （[AppLanguage.fromDeviceLocale]），无匹配回退英语。Compose 与非 Compose 路径共用此口径。
 */
fun Context.resolveAppLanguage(): AppLanguage {
    val stored = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, null)
    return if (stored != null) AppLanguage.fromTag(stored) else AppLanguage.fromDeviceLocale()
}

fun Context.currentAppLanguage(): AppLanguage = resolveAppLanguage()

fun Context.appLocalizedContext(language: AppLanguage = currentAppLanguage()): Context {
    val config = Configuration(resources.configuration)
    config.setLocale(Locale.forLanguageTag(language.contentTag))
    return createConfigurationContext(config)
}

private class AppLocalizedContextWrapper(
    base: Context,
    private val localizedContext: Context,
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedContext.resources
}

/**
 * 在根部提供「当前语言」，并把所选语言应用到 [LocalContext] / [LocalConfiguration]，
 * 这样 `stringResource` 会直接读取所选语言的字符串资源，切换即时生效（无需重建 Activity）。
 * 选择持久化到 SharedPreferences，下次启动自动恢复。
 */
@Composable
fun AppLocaleProvider(content: @Composable () -> Unit) {
    val baseContext = LocalContext.current
    val prefs = remember { baseContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var language by rememberSaveable {
        // 切过 → 持久化优先；没切过 → 按设备语言（首次冷启动跟随设备）。
        mutableStateOf(
            prefs.getString(KEY_LANGUAGE, null)?.let { AppLanguage.fromTag(it) }
                ?: AppLanguage.fromDeviceLocale()
        )
    }

    // Choosing the same displayed language can still leave automatic fallback and enter a market.
    var selectionRevision by remember { mutableIntStateOf(0) }
    // 用所选 locale 派生一个本地化 Context；stringResource 读取它的 resources。
    val localizedContext = remember(baseContext, language, selectionRevision) {
        AppLocalizedContextWrapper(baseContext, baseContext.appLocalizedContext(language))
    }

    // 金额展示控制器：首帧即按当前语言的币种渲染；语言变化时切换本地配置的币种和固定汇率。
    val currency = rememberCurrencyController(initialLanguage = language)
    LaunchedEffect(language, selectionRevision) {
        currency.updateLanguage(language)
    }

    LaunchedEffect(language) {
        LauncherShortcuts.publish(localizedContext)
    }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedContext.resources.configuration,
        androidx.compose.ui.platform.LocalLayoutDirection provides
            if (localizedContext.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
                androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
        LocalAppLanguage provides language,
        LocalCurrencyController provides currency,
        LocalSetAppLanguage provides { selected: AppLanguage ->
            prefs.edit().putString(KEY_LANGUAGE, selected.tag).apply()
            currency.updateLanguage(selected)
            language = selected
            selectionRevision++
        },
    ) {
        content()
    }
}
