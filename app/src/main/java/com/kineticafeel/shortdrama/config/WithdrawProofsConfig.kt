package com.kineticafeel.shortdrama.config

import android.content.Context
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import org.json.JSONObject

/**
 * 一条「Payment Proofs」社会证明（提现到账凭证）。纯展示数据，对应设计稿 1365-969 的凭证卡。
 *
 * @param name        用户名（如 "Maria S."）
 * @param rating      星级，约束在 0..5；0 表示不展示评分（用于凭证示例）
 * @param quote       用户评价
 * @param avatarColor 头像底色 ARGB（解析自 "#RRGGBB"）；无效 / 缺省走主题粉由 UI 兜底
 * @param avatarText  头像内展示文本（如附件里的 emoji）；为空时 UI 用姓名首字母兜底
 * @param amount      到账金额数字兜底；当 [amountText] 存在时不参与展示
 * @param amountText  已格式化到账金额，直接展示，不再经汇率换算
 * @param method      收款方式 / 机构
 * @param account     收款对象；为空时 UI 用姓名兜底
 * @param date        到账时间文案
 * @param txnId       交易号（已脱敏，原样展示）
 * @param country     凭证所属国家，用于公共列表的本国优先排序
 */
data class WithdrawProof(
    val name: String,
    val rating: Int,
    val quote: String,
    val avatarColor: Long?,
    val avatarText: String,
    val amount: Double,
    val amountText: String,
    val method: String,
    val account: String,
    val date: String,
    val txnId: String,
    val country: String = "",
)

/** 回执内的本地化标签；公共列表使用通用支付文案。 */
data class WithdrawProofReceiptLabels(
    val status: String,
    val recipient: String,
    val method: String,
    val date: String,
    val txn: String,
) {
    companion object {
        val US = WithdrawProofReceiptLabels(
            status = "Payment sent",
            recipient = "To",
            method = "Method",
            date = "Date",
            txn = "Transaction ID:",
        )

        val BR = WithdrawProofReceiptLabels(
            status = "Pix enviado",
            recipient = "Para",
            method = "Instituição",
            date = "Data",
            txn = "ID da transação:",
        )
    }
}

/** 提现页社会证明总配置（来自 assets/reward/withdraw_proofs_config.json，纯本地静态）。 */
data class WithdrawProofsConfig(
    val proofs: List<WithdrawProof>,
    val labels: WithdrawProofReceiptLabels,
) {
    companion object {
        /** 解析失败 / 配置缺失时的兜底，保证页面不崩（空列表时该区块整体不展示）。 */
        val DEFAULT = WithdrawProofsConfig(proofs = emptyList(), labels = WithdrawProofReceiptLabels.US)
    }
}

/**
 * withdraw_proofs_config.json 加载与解析器。
 *
 * 与档位配置（[WithdrawConfigLoader]）不同，社会证明是纯本地静态内容，**不接 Firebase 在线覆盖**，
 * 只提供 [load] 读取 assets 内置配置；解析失败回退 [WithdrawProofsConfig.DEFAULT]。
 */
object WithdrawProofsConfigLoader {

    private const val FILE_NAME = "reward/withdraw_proofs_config.json"
    private const val REGION_BR = "BR"
    private const val REGION_US = "US"
    private const val REGION_GLOBAL = "GLOBAL"

    /** 读取内置静态配置。解析失败回退 [WithdrawProofsConfig.DEFAULT]。 */
    fun load(
        context: Context,
        language: AppLanguage = context.currentAppLanguage(),
        market: AppMarket = AppMarket.current(language),
    ): WithdrawProofsConfig = runCatching {
        val raw = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
        parse(JSONObject(raw), language, market)
    }.getOrDefault(WithdrawProofsConfig.DEFAULT)

    internal fun parse(root: JSONObject, language: AppLanguage, market: AppMarket = AppMarket.fromLanguage(language)): WithdrawProofsConfig {
        val region = market.key.uppercase(java.util.Locale.ROOT)
        val shared = !market.supportsSpecialWithdraw
        // 三个真实出款市场保留独立凭证，其他市场（含默认市场）统一使用 GLOBAL。
        val sourceRegion = if (shared) REGION_GLOBAL else region
        val arr = root.optJSONArray(sourceRegion)
            ?: root.optJSONObject("proofsByRegion")?.optJSONArray(sourceRegion)
            ?: return WithdrawProofsConfig.DEFAULT
        val labels = parseReceiptLabels(root, sourceRegion, language)
        val proofs = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                val country = obj.optString("country").trim().uppercase(java.util.Locale.ROOT)
                    .ifBlank { if (shared) "" else region }
                val amountText = parseAmountText(obj, country)
                add(
                    WithdrawProof(
                        name = name,
                        rating = obj.optInt("rating", 5).coerceIn(0, 5),
                        quote = obj.optJSONObject("localizedQuote")?.optString(language.contentTag)
                            ?.takeIf(String::isNotBlank) ?: firstNonBlank(obj, "quote", "text"),
                        avatarColor = parseColorOrNull(obj.optString("avatarColor")),
                        avatarText = firstNonBlank(obj, "avatarText", "ava"),
                        amount = parseAmountValue(obj, amountText, country),
                        amountText = amountText,
                        method = firstNonBlank(obj, "method", "bank"),
                        account = obj.optString("account"),
                        date = obj.optString("date"),
                        txnId = firstNonBlank(obj, "txnId", "id"),
                        country = country,
                    )
                )
            }
        }
        // 仅公共列表按本国优先稳定排序；无本国素材时原序展示，金额不换算。
        val ordered = if (shared) proofs.sortedBy { if (it.country == region) 0 else 1 } else proofs
        return WithdrawProofsConfig(proofs = ordered, labels = labels)
    }

    private fun parseReceiptLabels(root: JSONObject, region: String, language: AppLanguage): WithdrawProofReceiptLabels {
        val defaults = if (region == REGION_BR) WithdrawProofReceiptLabels.BR else WithdrawProofReceiptLabels.US
        val obj = root.optJSONObject("_meta")?.optJSONObject("receipt_labels_i18n")
            ?.optJSONObject(region)?.optJSONObject(language.contentTag)
            ?: (if (region == REGION_GLOBAL) {
                root.optJSONObject("_meta")?.optJSONObject("receipt_labels_i18n")
                    ?.optJSONObject(REGION_US)?.optJSONObject(language.contentTag)
            } else null)
            ?: root.optJSONObject("_meta")?.optJSONObject("receipt_labels")
            ?.optJSONObject(region)
            ?: return defaults
        return WithdrawProofReceiptLabels(
            status = obj.optString("sent").ifBlank { defaults.status },
            recipient = obj.optString("to").ifBlank { defaults.recipient },
            method = obj.optString("via").ifBlank { defaults.method },
            date = obj.optString("date").ifBlank { defaults.date },
            txn = obj.optString("txid").ifBlank { defaults.txn },
        )
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> obj.optString(key).takeIf { it.isNotBlank() } }.orEmpty()

    private fun parseAmountText(obj: JSONObject, region: String): String {
        val configured = firstNonBlank(obj, "amountText")
        if (configured.isNotBlank()) return configured
        val raw = obj.optString("amt").takeIf { it.isNotBlank() } ?: return ""
        if (raw.contains("$") || raw.startsWith("Rp")) return raw
        return when (region) {
            REGION_BR -> "R$ $raw"
            "ID" -> "Rp$raw"
            else -> "$$raw"
        }
    }

    private fun parseAmountValue(obj: JSONObject, amountText: String, region: String): Double {
        if (obj.has("amount")) return obj.optDouble("amount", 0.0)
        val number = amountText
            .replace("R$", "")
            .removePrefix("Rp")
            .replace("$", "")
            .trim()
        val normalized = if (region == REGION_BR || region == "ID") {
            number.replace(".", "").replace(",", ".")
        } else {
            number.replace(",", "")
        }
        return normalized.toDoubleOrNull() ?: 0.0
    }

    /** 把 "#RRGGBB" / "#AARRGGBB" 解析为 ARGB Long；非法 / 空返回 null（UI 走兜底色）。 */
    private fun parseColorOrNull(value: String?): Long? {
        val hex = value?.trim()?.removePrefix("#")?.takeIf { it.length == 6 || it.length == 8 } ?: return null
        val rgb = hex.toLongOrNull(16) ?: return null
        // 6 位补足不透明 alpha。
        return if (hex.length == 6) 0xFF000000L or rgb else rgb
    }
}
