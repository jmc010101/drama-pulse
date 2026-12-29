package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BadgePink
import com.kineticafeel.shortdrama.ui.theme.SunsetAccent
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.SunsetOutline
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun EmailAccountDialogContent(
    initial: PaymentAccount?,
    onConfirm: (PaymentAccount) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val service = remember { WithdrawPayoutController.get(context) }
    val verified = initial?.takeIf { it.method == WithdrawPaymentMethod.TREMENDOUS && it.emailVerified }
    var editing by remember(verified) { mutableStateOf(verified == null) }
    val controller = remember(verified) {
        EmailVerificationController(service::sendEmailCode, service::verifyEmailCode, onEvent = ReelPerksAnalytics::emailVerification)
            .apply { editEmail(verified?.keyValue.orEmpty()) }
    }
    val errors = remember { PayoutErrorCatalog.load(context) }
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis() / 1000L; delay(1000L) }
    }
    DisposableEffect(controller, editing) {
        if (editing) controller.show()
        onDispose { if (editing) controller.dismiss() }
    }
    val codeSent = controller.sentEmail != null
    val remaining = (controller.cooldownEndsAt - now).coerceAtLeast(0L)
    val gradient = SunsetAction
    Column(
        Modifier.width(343.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF221E21)).border(1.dp, SunsetOutline, RoundedCornerShape(22.dp))
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PaymentAccountIcon()
        Text(stringResource(R.string.email_link_title), color = Color.White,
            fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        PixField(
            label = stringResource(R.string.email_link_address),
            value = controller.email,
            onValueChange = controller::editEmail,
            hint = stringResource(R.string.email_link_address),
            keyboardType = KeyboardType.Email,
            enabled = editing && !controller.busy,
        )
        if (!editing) {
            Text(stringResource(R.string.email_link_saved), color = Color(0xFFBAAEAE), fontSize = 12.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DialogButton(stringResource(R.string.email_link_close), Color(0xFFFFF5F5),
                    SolidColor(Color(0xFF402C29)), true, onDismiss)
                DialogButton(stringResource(R.string.email_link_change), Color.White, gradient, true) {
                    editing = true
                }
            }
        } else {
            if (codeSent) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixField(
                        label = stringResource(R.string.email_link_code), value = controller.code,
                        onValueChange = controller::editCode,
                        hint = stringResource(R.string.email_link_code),
                        keyboardType = KeyboardType.Ascii, enabled = !controller.busy,
                    )
                    Text(
                        if (remaining > 0) stringResource(R.string.email_link_resend_wait, remaining.toInt())
                        else stringResource(R.string.email_link_resend),
                        color = if (controller.canSend(now)) SunsetAccent else Color(0xFFBAAEAE),
                        fontSize = 12.sp, textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth().then(
                            if (controller.canSend(now)) Modifier.noRippleClickable { scope.launch { controller.send() } }
                            else Modifier
                        ).padding(vertical = 4.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                val serviceError = controller.error as? PayoutServiceException
                // 验证接口也会用 InvalidParameter (2) 表示验证码错误；发送/重发与提现保留原映射。
                val displayResult = if (controller.errorDuringVerification && serviceError?.result == 2) {
                    163
                } else serviceError?.result
                val expired = codeSent && controller.expireAt > 0L && now >= controller.expireAt
                Text(
                    text = when {
                        serviceError != null -> errors.message(language, displayResult, serviceError.httpCode)
                        controller.error != null -> stringResource(R.string.email_link_failed)
                        expired -> stringResource(R.string.email_link_expired)
                        verified != null -> stringResource(R.string.email_link_change_note)
                        else -> stringResource(R.string.email_link_note)
                    },
                    color = if (controller.error != null || expired) BadgePink else Color(0xFFBAAEAE),
                    fontSize = 12.sp,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DialogButton(stringResource(R.string.pix_link_cancel), Color(0xFFFFF5F5),
                        SolidColor(Color(0xFF402C29)), true, onDismiss)
                    DialogButton(
                        text = when {
                            controller.busy -> stringResource(R.string.email_link_working)
                            !codeSent && remaining > 0 -> stringResource(R.string.email_link_resend_wait, remaining.toInt())
                            codeSent -> stringResource(R.string.email_link_verify)
                            else -> stringResource(R.string.email_link_send)
                        },
                        textColor = Color.White, background = gradient,
                        enabled = if (codeSent) controller.canVerify(now) else controller.canSend(now),
                        onClick = {
                            scope.launch {
                                if (codeSent) controller.verify()?.let(onConfirm) else controller.send()
                            }
                        },
                    )
                }
            }
        }
    }
}
