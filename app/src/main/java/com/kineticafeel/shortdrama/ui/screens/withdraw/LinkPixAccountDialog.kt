package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.theme.ReelPerksTabActive
import com.kineticafeel.shortdrama.ui.theme.PlayerProgressPurple
import com.kineticafeel.shortdrama.ui.theme.BadgePink

/* ----------------------------- 弹框配色（设计稿 2175-979 专属） ----------------------------- */

private val DialogSurface = Color(0xFF1E1E20)       // 弹框底
private val FieldBg = Color(0xFF272729)             // 输入框底
private val FieldBorder = Color(0xFF2E2E33)         // 输入框描边
private val FieldHint = Color(0xFFA1A1A1)           // 占位文字
private val NoteGray = Color(0xFF808080)            // 底部说明
private val CancelBg = Color(0xFF39393B)            // 取消按钮底
private val CancelText = Color(0xFFFFF5F5)          // 取消按钮文字
private val WalletLinkEnabledBg = Color(0xFF604DF6)
private val WalletLinkDisabledBg = Color(0xFF3A2F93)

/**
 * 「绑定收款账户」弹框 —— 复刻设计稿 2175-979。
 *
 * 巴西绑定 PIX/CPF，印尼绑定钱包，美国通过验证码绑定收款邮箱。
 *
 * 注意：[Dialog] 会新建窗口，其内部 stringResource 默认回退设备语言而非 App 所选语言
 * （见 [com.kineticafeel.shortdrama.ui.components.RewardDialog] 同款注意）。这里在内容根部
 * 重新提供「按 App 语言本地化」的 Context / Configuration，保证弹框文案随所选语言展示。
 *
 * @param initial    已绑定账户（编辑时回填）；null 表示新增。
 * @param onConfirm  点击 Link 且校验通过：回传组装好的 [PaymentAccount]。
 * @param onDismiss  取消 / 点外部关闭。
 */
@Composable
fun LinkPixAccountDialog(
    paymentMethod: WithdrawPaymentMethod,
    initial: PaymentAccount?,
    onConfirm: (PaymentAccount) -> Unit,
    onDismiss: () -> Unit,
    targetOrg: IndonesiaTargetOrg = IndonesiaTargetOrg.DANA,
    nameMismatch: Boolean = false,
) {
    Dialog(onDismissRequest = onDismiss) {
        val appLanguage = LocalAppLanguage.current
        val baseContext = LocalContext.current
        val localizedContext = remember(baseContext, appLanguage) {
            baseContext.appLocalizedContext(appLanguage)
        }
        CompositionLocalProvider(
            LocalContext provides localizedContext,
            LocalConfiguration provides localizedContext.resources.configuration,
        ) {
            if (paymentMethod == WithdrawPaymentMethod.LOCAL || paymentMethod == WithdrawPaymentMethod.PAYPAL) {
                LocalAccountDialogContent(com.kineticafeel.shortdrama.config.AppMarket.current(), initial, onConfirm, onDismiss)
            } else if (paymentMethod == WithdrawPaymentMethod.INDONESIA_WALLET) {
                IndonesiaAccountDialogContent(targetOrg, initial, nameMismatch, onConfirm, onDismiss)
            } else if (paymentMethod == WithdrawPaymentMethod.TREMENDOUS) {
                EmailAccountDialogContent(initial, onConfirm, onDismiss)
            } else {
                DialogContent(
                    initial = initial,
                    nameMismatch = nameMismatch,
                    onConfirm = onConfirm,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun DialogContent(
    initial: PaymentAccount?,
    nameMismatch: Boolean,
    onConfirm: (PaymentAccount) -> Unit,
    onDismiss: () -> Unit,
) {
    var cpf by rememberSaveable(initial) { mutableStateOf(initial?.cpf.orEmpty()) }
    var fullName by rememberSaveable(initial) { mutableStateOf(initial?.fullName.orEmpty()) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    var cpfTouched by remember { mutableStateOf(false) }
    var nameTouched by remember { mutableStateOf(false) }
    var cpfFocused by remember { mutableStateOf(false) }
    var nameFocused by remember { mutableStateOf(false) }
    var mismatch by rememberSaveable(nameMismatch) { mutableStateOf(nameMismatch) }
    val cpfError = (attempted || cpfTouched) && !isValidBrazilCpf(cpf)
    val nameError = mismatch || (attempted || nameTouched) && !isValidBrazilPayeeName(fullName)
    val focusManager = LocalFocusManager.current

    fun submit() {
        attempted = true
        if (!isValidBrazilCpf(cpf) || !isValidBrazilPayeeName(fullName)) return
        focusManager.clearFocus()
        onConfirm(PaymentAccount(
            cpf = cpf.trim(),
            keyType = PixKeyType.CPF,
            keyValue = cpf.trim(),
            fullName = fullName.trim(),
            method = WithdrawPaymentMethod.PIX,
        ))
    }

    Column(
        modifier = Modifier
            .width(315.dp)
            .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.85f).dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(DialogSurface)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.pix_link_title),
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (initial != null && !initial.hasRequiredPayoutDetails && !nameMismatch) {
            Text(stringResource(R.string.pix_complete_details), color = BadgePink, fontSize = 12.sp)
        }
        PixField(
            label = stringResource(R.string.pix_cpf_label),
            value = cpf,
            onValueChange = { cpf = it; mismatch = false },
            hint = stringResource(R.string.pix_cpf_hint),
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Next,
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
            isError = cpfError,
            errorText = if (cpfError) stringResource(R.string.pix_cpf_invalid) else null,
            modifier = Modifier.onFocusChanged {
                if (cpfFocused && !it.isFocused) cpfTouched = true
                cpfFocused = it.isFocused
            },
        )
        PixField(
            label = stringResource(R.string.pix_name_label),
            value = fullName,
            onValueChange = { fullName = it; mismatch = false },
            hint = stringResource(R.string.pix_name_hint),
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { submit() }),
            isError = nameError,
            errorText = when {
                mismatch -> stringResource(R.string.pix_name_mismatch)
                nameError -> stringResource(R.string.pix_name_invalid)
                else -> null
            },
            modifier = Modifier.onFocusChanged {
                if (nameFocused && !it.isFocused) nameTouched = true
                nameFocused = it.isFocused
            },
        )
        Text(stringResource(R.string.pix_name_note), color = NoteGray, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DialogButton(stringResource(R.string.pix_link_cancel), CancelText, SolidColor(CancelBg), true, onDismiss)
            DialogButton(stringResource(R.string.pix_link_confirm), Color.White,
                Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)), true, ::submit)
        }
    }
}

@Composable
private fun IndonesiaAccountDialogContent(
    targetOrg: IndonesiaTargetOrg,
    initial: PaymentAccount?,
    nameMismatch: Boolean,
    onConfirm: (PaymentAccount) -> Unit,
    onDismiss: () -> Unit,
) {
    var number by rememberSaveable(targetOrg, initial) { mutableStateOf(initial?.keyValue.orEmpty()) }
    var fullName by rememberSaveable(targetOrg, initial) { mutableStateOf(initial?.fullName.orEmpty()) }
    var numberTouched by remember(targetOrg, initial) { mutableStateOf(false) }
    var numberFocused by remember(targetOrg, initial) { mutableStateOf(false) }
    var nameTouched by remember(targetOrg, initial) { mutableStateOf(false) }
    var nameFocused by remember(targetOrg, initial) { mutableStateOf(false) }
    val numberValid = isValidIndonesiaWalletNumber(number)
    val nameValid = isValidIndonesiaPayeeName(fullName)
    val mismatch = nameMismatch && initial != null &&
        matchesIndonesiaWalletDetails(number, fullName, initial.keyValue, initial.fullName)
    val canSubmit = numberValid && nameValid && !mismatch
    val numberError = numberTouched && !numberValid
    val nameError = mismatch || nameTouched && !nameValid
    val focus = LocalFocusManager.current
    val fieldHint = stringResource(R.string.wallet_field_hint)
    fun submit() {
        if (!canSubmit) return
        focus.clearFocus()
        val walletNumber = normalizeIndonesiaWalletNumber(number)
        onConfirm(PaymentAccount(
            cpf = walletNumber, keyType = PixKeyType.PHONE, keyValue = walletNumber,
            fullName = fullName.trim(), method = WithdrawPaymentMethod.INDONESIA_WALLET, targetOrg = targetOrg,
        ))
    }
    Column(
        Modifier.width(315.dp)
            .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.85f).dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(DialogSurface).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.wallet_link_title),
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        PixField(
            label = stringResource(R.string.wallet_number_label), value = number, onValueChange = { number = it },
            hint = fieldHint, keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Next,
            keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
            isError = numberError,
            errorText = if (numberError) stringResource(R.string.wallet_number_invalid) else null,
            modifier = Modifier.onFocusChanged {
                if (numberFocused && !it.isFocused) numberTouched = true
                numberFocused = it.isFocused
            },
        )
        if (!numberError) Text(stringResource(R.string.wallet_number_invalid), color = NoteGray, fontSize = 12.sp)
        PixField(
            label = stringResource(R.string.wallet_account_holder_name),
            value = fullName,
            onValueChange = { fullName = it },
            hint = fieldHint,
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { submit() }),
            isError = nameError,
            errorText = when {
                mismatch -> stringResource(R.string.wallet_name_mismatch)
                nameError -> stringResource(R.string.wallet_name_invalid)
                else -> null
            },
            modifier = Modifier.onFocusChanged {
                if (nameFocused && !it.isFocused) nameTouched = true
                nameFocused = it.isFocused
            },
        )
        Text(stringResource(R.string.wallet_name_note), color = NoteGray, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DialogButton(
                stringResource(R.string.pix_link_cancel), CancelText, SolidColor(CancelBg), true, onDismiss,
                modifier = Modifier.weight(1f), buttonCorners = 8.dp,
            )
            DialogButton(
                text = stringResource(R.string.pix_link_confirm),
                textColor = Color.White,
                background = SolidColor(WalletLinkEnabledBg),
                enabled = canSubmit,
                onClick = ::submit,
                modifier = Modifier.weight(1f),
                buttonCorners = 8.dp,
                disabledBackground = SolidColor(WalletLinkDisabledBg),
            )
        }
    }
}

@Composable
internal fun PixField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    errorText: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = label, color = Color.White, fontSize = 14.sp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .background(FieldBg)
                .border(
                    if (isError) 2.dp else 1.dp,
                    if (isError) BadgePink else FieldBorder,
                    androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                enabled = enabled,
                onValueChange = onValueChange,
                singleLine = true,
                cursorBrush = SolidColor(Color.White),
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardType,
                    imeAction = imeAction,
                ),
                keyboardActions = keyboardActions,
                modifier = modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(text = hint, color = FieldHint, fontSize = 14.sp)
                    }
                    inner()
                },
            )
        }
        errorText?.let { Text(it, color = BadgePink, fontSize = 12.sp) }
    }
}

@Composable
internal fun DialogButton(
    text: String,
    textColor: Color,
    background: Brush,
    enabled: Boolean,
    onClick: () -> Unit,
) = DialogButton(text, textColor, background, enabled, onClick, Modifier.width(135.dp), 32.dp)

@Composable
private fun DialogButton(
    text: String,
    textColor: Color,
    background: Brush,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    buttonCorners: Dp,
    disabledBackground: Brush? = null,
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(buttonCorners))
            .background(if (enabled) background else disabledBackground ?: background)
            .graphicsLayer { this.alpha = if (enabled) 1f else 0.5f }
            .clickable(
                enabled = enabled, role = Role.Button, interactionSource = null, indication = null, onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
