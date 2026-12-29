package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline

/** Ordinary markets bind locally. No name input, verification request, or payout service call. */
@Composable
internal fun LocalAccountDialogContent(
    market: AppMarket,
    initial: PaymentAccount?,
    onConfirm: (PaymentAccount) -> Unit,
    onDismiss: () -> Unit,
) {
    val base = LocalContext.current
    val localized = remember(base) {
        val selected = base.getSharedPreferences("app_settings", android.content.Context.MODE_PRIVATE)
            .getString("app_language", null)
        val locale = selected?.let(java.util.Locale::forLanguageTag) ?: java.util.Locale.getDefault()
        base.createConfigurationContext(android.content.res.Configuration(base.resources.configuration).apply { setLocale(locale) })
    }
    CompositionLocalProvider(
        LocalContext provides localized,
        androidx.compose.ui.platform.LocalConfiguration provides localized.resources.configuration,
        androidx.compose.ui.platform.LocalLayoutDirection provides
            if (localized.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
                androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
    ) {
        LocalAccountForm(market, initial, onConfirm, onDismiss)
    }
}

@Composable
private fun LocalAccountForm(market: AppMarket, initial: PaymentAccount?, onConfirm: (PaymentAccount) -> Unit, onDismiss: () -> Unit) {
    val profile = remember(market) { market.localWithdrawalProfile() }
    var value by rememberSaveable(market, initial) { mutableStateOf(initial?.keyValue.orEmpty()) }
    var bank by rememberSaveable(market, initial) { mutableStateOf(initial?.bankName.orEmpty()) }
    val context = LocalContext.current
    val appName = remember(context) { context.applicationInfo.loadLabel(context.packageManager).toString() }
    val canSave = localAccountFieldsValid(profile, value, bank)
    Column(
        Modifier.width(343.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF221E21)).border(1.dp, SunsetOutline, RoundedCornerShape(22.dp))
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PaymentAccountIcon()
        Text(profile.channel, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        profile.fields.forEachIndexed { index, field ->
            val isBank = field == LocalAccountField.BANK_NAME
            PixField(
                label = stringResource(field.labelRes),
                hint = stringResource(field.labelRes),
                value = if (isBank) bank else value,
                onValueChange = { if (isBank) bank = it else value = it },
                keyboardType = when (field) {
                    LocalAccountField.PHONE -> KeyboardType.Phone
                    LocalAccountField.EMAIL, LocalAccountField.UPI -> KeyboardType.Email
                    else -> KeyboardType.Text
                },
                imeAction = if (index == profile.fields.lastIndex) ImeAction.Done else ImeAction.Next,
            )
        }
        Text(stringResource(R.string.local_account_note), color = Color(0xFFA7A7AD), fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DialogButton(stringResource(R.string.local_account_cancel), Color(0xFFCCCCCC), SolidColor(Color(0xFF402C29)), true, onDismiss)
            DialogButton(stringResource(R.string.local_account_save), Color.White,
                SunsetAction, canSave,
                onClick = {
                    if (canSave) onConfirm(PaymentAccount(
                        cpf = value.trim(), keyType = if (profile.fields.first() == LocalAccountField.EMAIL) PixKeyType.EMAIL else PixKeyType.PHONE,
                        keyValue = value.trim(), fullName = appName, method = market.paymentMethod,
                        marketKey = market.key, bankName = bank.trim(),
                    ))
                })
        }
    }
}

internal fun localAccountFieldsValid(profile: LocalWithdrawalProfile, value: String, bank: String): Boolean {
    val account = value.trim()
    if (account.isEmpty()) return false
    if (LocalAccountField.BANK_NAME in profile.fields && bank.isBlank()) return false
    return when (profile.fields.first()) {
        LocalAccountField.EMAIL -> account.length <= 254 && Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(account)
        LocalAccountField.UPI -> Regex("[^\\s@]+@[^\\s@]+").matches(account)
        else -> true // Country-specific providers own format validation; these entries remain local-only.
    }
}
