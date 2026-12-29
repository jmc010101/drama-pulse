package com.kineticafeel.shortdrama.data

import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * 一种「展示币种」及其格式化规则。基准金额（内部计算单位，值等同美元）经它转成展示字符串。
 *
 * 设计：货币展示与「内部计算」彻底解耦——内部所有金额、门槛判定都在基准单位上进行，这里只负责
 * 最终怎么显示。由 CurrencyController 按业务国家选择本币、汇率、符号和精度，
 * 巴西 / 印尼特殊档保留配置中的固定地区价，普通地区金额统一按本地固定汇率从 USD 换算。
 */
sealed interface MoneyDisplay {
    /** 新地区统一走本币格式；例如 IDR 展示 Rp1.000，不带小数。 */
    data class LocalCurrency(val code: String, val localeTag: String, val rate: Double, val decimals: Int = 0, val symbol: String? = null) : MoneyDisplay {
        override fun format(amount: Double): String = formatFixed(amount * rate)
        override fun formatCompact(amount: Double): String = format(amount)
        override fun formatFixed(amount: Double): String = NumberFormat.getCurrencyInstance(Locale.forLanguageTag(localeTag)).apply {
            currency = Currency.getInstance(code)
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
            if (symbol != null && this is java.text.DecimalFormat) {
                decimalFormatSymbols = decimalFormatSymbols.apply { currencySymbol = symbol }
            }
            roundingMode = RoundingMode.HALF_UP
        }.format(amount)
    }
    /** 普通格式（两位小数风格），如余额 / 提现记录。 */
    fun format(amount: Double): String

    /** 紧凑格式（整数省略小数），用于签到 item、档位卡等空间有限处。 */
    fun formatCompact(amount: Double): String

    /**
     * 「固定值」格式：把 [amount] 当作**已是本币种**的金额直接展示，**不做任何汇率换算**，整数省略小数、
     * 非整数保留两位（与 [formatCompact] 同取整规则）。用于档位「区域固定价」——配置里写 0,50 / 1,50 / 540
     * 就原样展示，不会被 BRL 的「≥1 取整」抹成 R$2。
     */
    fun formatFixed(amount: Double): String

    /**
     * 美元（基准币种，rate=1）。金额即基准值，不换算；格式沿用历史展示规则：
     * [format] 恒两位小数（$999.90），[formatCompact] 整额省略小数（$8 / $8.88）。
     */
    data object Usd : MoneyDisplay {
        private val locale: Locale = Locale.US

        private fun formatter(): NumberFormat =
            NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance("USD") }

        override fun format(amount: Double): String = formatter().format(amount)

        override fun formatCompact(amount: Double): String = formatter().apply {
            if (amount % 1.0 == 0.0) {
                minimumFractionDigits = 0
                maximumFractionDigits = 0
            }
        }.format(amount)

        // 美元为基准币种，不换算：固定值格式与紧凑格式完全一致。
        override fun formatFixed(amount: Double): String = formatCompact(amount)
    }

    /**
     * 巴西雷亚尔。展示值 = 基准金额 × [rate]，再取整：
     *  - ≥ 1：四舍五入到整数（R$ 515），让提现档位 / 余额是干净整数；
     *  - < 1：保留两位（R$ 0,52），避免 $0.1 特殊档、小额奖励被取整抹成 0/1。
     * 符号与千分位 / 小数分隔符走 pt-BR 习惯（R$ 1.234 / R$ 0,52）。format 与 formatCompact 同规则。
     */
    data class Brl(val rate: Double) : MoneyDisplay {
        private val locale: Locale = Locale("pt", "BR")

        override fun format(amount: Double): String = formatConverted(amount)

        override fun formatCompact(amount: Double): String = formatConverted(amount)

        /**
         * 固定值：[amount] 已是雷亚尔，直接展示、不乘 [rate]。取整规则按「是否整数」而非「是否 ≥1」，
         * 这样配置里的 R$ 0,50 / R$ 1,50 都原样保留两位小数（不会像 [formatConverted] 那样 ≥1 抹成整数）。
         */
        override fun formatFixed(amount: Double): String {
            val formatter = NumberFormat.getCurrencyInstance(locale).apply {
                currency = Currency.getInstance("BRL")
                roundingMode = RoundingMode.HALF_UP
            }
            if (amount % 1.0 == 0.0) {
                formatter.minimumFractionDigits = 0
                formatter.maximumFractionDigits = 0
            } else {
                formatter.minimumFractionDigits = 2
                formatter.maximumFractionDigits = 2
            }
            return formatter.format(amount)
        }

        private fun formatConverted(amount: Double): String {
            val converted = amount * rate
            val formatter = NumberFormat.getCurrencyInstance(locale).apply {
                currency = Currency.getInstance("BRL")
                roundingMode = RoundingMode.HALF_UP
            }
            if (converted >= 1.0) {
                formatter.minimumFractionDigits = 0
                formatter.maximumFractionDigits = 0
            } else {
                formatter.minimumFractionDigits = 2
                formatter.maximumFractionDigits = 2
            }
            return formatter.format(converted)
        }
    }
}
