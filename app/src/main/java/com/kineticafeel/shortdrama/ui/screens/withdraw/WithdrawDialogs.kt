package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.Dialog
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.ReelPerksTabActive
import com.kineticafeel.shortdrama.ui.theme.PlayerProgressPurple
import com.kineticafeel.shortdrama.ui.theme.BadgePink

private val DialogSurface = Color(0xFF1E1E20)
private val RowLabelGray = Color(0xFF999999)
private val CancelBg = Color(0xFF39393B)
private val CancelText = Color(0xFFFFF5F5)
private val SubmittedGold = Color(0xFFFED001)

/**
 * 在弹框内重新提供「按 App 语言本地化」的 Context / Configuration。
 * [Dialog] 新建窗口后内部 stringResource 默认回退设备语言，这里纠正（同 RewardDialog 注意）。
 */
@Composable
private fun LocalizedDialogContent(content: @Composable () -> Unit) {
    val appLanguage = LocalAppLanguage.current
    val baseContext = LocalContext.current
    val localizedContext = remember(baseContext, appLanguage) {
        baseContext.appLocalizedContext(appLanguage)
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedContext.resources.configuration,
        content = content,
    )
}

/**
 * 「确认提现」弹框 —— 复刻设计稿 1365-525。
 * 展示金额 / 收款方式 / 账户，Cancel 关闭、Confirm 执行提现。
 *
 * @param submitting 提交进行中：Confirm 按钮文字替换为白色转圈并拦截再次点击，Cancel 一并禁用，
 *                   避免接口慢时重复提交 / 中途关框。由 [WithdrawController.isSubmitting] 驱动。
 */
@Composable
fun WithdrawConfirmDialog(
    amount: String,
    method: String,
    account: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    submitting: Boolean = false,
) {
    Dialog(onDismissRequest = { if (!submitting) onCancel() }) {
        LocalizedDialogContent {
            Column(
                modifier = Modifier
                    .width(315.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DialogSurface)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    text = stringResource(R.string.withdraw_confirm_title),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ConfirmRow(stringResource(R.string.withdraw_confirm_amount), amount)
                    ConfirmRow(stringResource(R.string.withdraw_confirm_collection), method)
                    ConfirmRow(stringResource(R.string.withdraw_confirm_account), account)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    PillButton(
                        text = stringResource(R.string.withdraw_confirm_cancel),
                        textColor = CancelText,
                        background = SolidColor(CancelBg),
                        modifier = Modifier.weight(1f),
                        enabled = !submitting,
                        onClick = onCancel,
                    )
                    PillButton(
                        text = stringResource(R.string.withdraw_confirm_confirm),
                        textColor = Color.White,
                        background = Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)),
                        modifier = Modifier.weight(1f),
                        loading = submitting,
                        onClick = onConfirm,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = RowLabelGray,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.4f),
        )
    }
}

/** Record details dialog that reuses the withdrawal confirmation styling. */
@Composable
fun WithdrawRecordDetailDialog(
    amount: String,
    method: String,
    account: String,
    status: String,
    time: String,
    recordNo: String?,
    onDismiss: () -> Unit,
    nameMismatch: Boolean = false,
    nameMismatchMessageRes: Int = R.string.pix_name_mismatch,
    onCorrectAccount: (() -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss) {
        LocalizedDialogContent {
            Column(
                modifier = Modifier
                    .width(315.dp)
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.85f).dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DialogSurface)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    text = stringResource(R.string.withdraw_record_detail_title),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ConfirmRow(stringResource(R.string.withdraw_confirm_amount), amount)
                    ConfirmRow(stringResource(R.string.withdraw_confirm_collection), method)
                    ConfirmRow(stringResource(R.string.withdraw_confirm_account), account)
                    ConfirmRow(stringResource(R.string.withdraw_record_detail_status), status)
                    ConfirmRow(stringResource(R.string.withdraw_record_detail_time), time)
                    recordNo?.let {
                        ConfirmRow(stringResource(R.string.withdraw_record_detail_record_no), it)
                    }
                }
                if (nameMismatch) {
                    Text(stringResource(nameMismatchMessageRes), color = BadgePink, fontSize = 14.sp)
                }
                onCorrectAccount?.let { correct ->
                    PillButton(
                        text = stringResource(R.string.pix_correct_account),
                        textColor = Color.White,
                        background = Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = correct,
                    )
                }
                PillButton(
                    text = stringResource(R.string.withdraw_record_detail_close),
                    textColor = Color.White,
                    background = Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss,
                )
            }
        }
    }
}

/**
 * 「提现申请已提交」弹框 —— 复刻设计稿 1365-570。
 * 沙漏插画 + 标题 + 金额·待审核 + Got it（点击关闭并打开记录页）。
 */
@Composable
fun WithdrawSubmittedDialog(
    amountStatus: String,
    onGotIt: () -> Unit,
) {
    Dialog(onDismissRequest = onGotIt) {
        LocalizedDialogContent {
            Column(
                modifier = Modifier
                    .width(315.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DialogSurface)
                    .padding(start = 15.dp, end = 14.dp, top = 20.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Image(
                        painter = painterResource(R.mipmap.withdraw_submitted),
                        contentDescription = null,
                        modifier = Modifier.size(84.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Text(
                        text = stringResource(R.string.withdraw_submitted_title),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = amountStatus,
                        color = SubmittedGold,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
                PillButton(
                    text = stringResource(R.string.withdraw_post_watch_checkin_confirm),
                    textColor = Color.White,
                    background = Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onGotIt,
                )
            }
        }
    }
}

/** 真实 API 提现成功弹框，Figma 6562:1470。金额和下一轮观看要求由结算结果传入。 */
@Composable
fun WithdrawSuccessDialog(
    amount: String,
    nextAmount: String?,
    remainingEpisodes: Int,
    onGotIt: () -> Unit,
    onContinueWatching: () -> Unit,
) {
    Dialog(onDismissRequest = onGotIt) {
        LocalizedDialogContent {
            Column(
                modifier = Modifier
                    .width(315.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DialogSurface)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 15.dp, end = 14.dp, top = 20.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.withdraw_success),
                        contentDescription = null,
                        modifier = Modifier.size(84.dp),
                        contentScale = ContentScale.Crop,
                    )
                    Text(
                        text = stringResource(R.string.withdraw_success_title),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.withdraw_success_received),
                            color = Color(0xFFA1A1A1),
                            fontSize = 14.sp,
                        )
                        Text(
                            text = amount,
                            color = SubmittedGold,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(min = if (nextAmount != null) 145.dp else 100.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PillButton(
                        text = stringResource(R.string.withdraw_submitted_got_it),
                        textColor = Color.White,
                        background = Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onGotIt,
                    )
                    PillButton(
                        text = stringResource(R.string.withdraw_success_continue_watching),
                        textColor = ReelPerksTabActive,
                        background = SolidColor(Color.Transparent),
                        modifier = Modifier.fillMaxWidth().border(1.dp, ReelPerksTabActive, RoundedCornerShape(32.dp)),
                        onClick = onContinueWatching,
                    )
                    if (nextAmount != null) {
                        val template = stringResource(
                            if (remainingEpisodes > 0) R.string.withdraw_success_next
                            else R.string.withdraw_success_next_ready,
                        )
                        val parts = template.replace("%2\$d", remainingEpisodes.toString())
                            .split("%1\$s", limit = 2)
                        Text(
                            text = buildAnnotatedString {
                                append(parts[0])
                                withStyle(SpanStyle(color = SubmittedGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)) {
                                    append(nextAmount)
                                }
                                if (parts.size > 1) append(parts[1])
                            },
                            color = Color(0xFFA1A1A1),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(270.dp),
                        )
                    }
                }
            }
        }
    }
}

@Preview(locale = "en", showBackground = true, backgroundColor = 0xFF5F5F5F)
@Composable
private fun WithdrawSuccessDialogPreview() {
    WithdrawSuccessDialog("R$0.30", "R$0.50", 3, {}, {})
}

@Preview(locale = "en", showBackground = true, backgroundColor = 0xFF5F5F5F)
@Composable
private fun WithdrawSuccessWithoutNextDialogPreview() {
    WithdrawSuccessDialog("R$0.30", null, 0, {}, {})
}

/** 已激活观看循环档位达标后的阻塞弹框：本轮不提交，必须等待之后某日签到。 */
@Composable
fun WithdrawPostWatchCheckInDialog(
    canCheckInToday: Boolean,
    onGotIt: () -> Unit,
) {
    Dialog(onDismissRequest = onGotIt) {
        LocalizedDialogContent {
            Column(
                modifier = Modifier
                    .width(315.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DialogSurface)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.withdraw_post_watch_checkin_title),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(
                            if (canCheckInToday) R.string.withdraw_post_watch_checkin_message_today
                            else R.string.withdraw_post_watch_checkin_message,
                        ),
                        color = RowLabelGray,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                PillButton(
                    text = stringResource(R.string.withdraw_submitted_got_it),
                    textColor = Color.White,
                    background = Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onGotIt,
                )
            }
        }
    }
}

/**
 * 「改道到更高档」提示弹框 —— 用户提现低特殊档（0.1）但更高特殊档（0.3）也已满足时阻塞提示。
 * 确认即改提更高档（进入既有金额确认弹框），取消则关闭不提现。金额由调用方按地区格式化好传入
 * （[higherAmount] 如巴西 R$1,50）。样式与本文件其余弹框统一。
 */
@Composable
fun WithdrawUpgradeDialog(
    higherAmount: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel) {
        LocalizedDialogContent {
            // 把消息里的金额占位符替换为金色高亮片段（直接用未格式化模板，避免按地区拆词）。
            val messageTemplate = stringResource(R.string.withdraw_upgrade_message)
            val messageParts = messageTemplate.split("%1\$s", limit = 2)
            val message = buildAnnotatedString {
                append(messageParts.getOrElse(0) { "" })
                withStyle(SpanStyle(color = SubmittedGold, fontWeight = FontWeight.SemiBold)) {
                    append(higherAmount)
                }
                if (messageParts.size > 1) append(messageParts[1])
            }
            Column(
                modifier = Modifier
                    .width(315.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DialogSurface)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        painter = painterResource(R.mipmap.ic_reward_money),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Text(
                        text = stringResource(R.string.withdraw_upgrade_title),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = message,
                        color = RowLabelGray,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    PillButton(
                        text = stringResource(R.string.withdraw_confirm_cancel),
                        textColor = CancelText,
                        background = SolidColor(CancelBg),
                        modifier = Modifier.weight(1f),
                        onClick = onCancel,
                    )
                    PillButton(
                        text = stringResource(R.string.withdraw_upgrade_confirm, higherAmount),
                        textColor = Color.White,
                        background = Brush.horizontalGradient(listOf(ReelPerksTabActive, PlayerProgressPurple)),
                        modifier = Modifier.weight(1f),
                        onClick = onConfirm,
                    )
                }
            }
        }
    }
}

@Composable
private fun PillButton(
    text: String,
    textColor: Color,
    background: Brush,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    onClick: () -> Unit,
) {
    // loading 时拦截点击并以转圈替换文字；enabled=false 时置灰并拦点。两者都禁止 onClick 触发。
    val clickable = enabled && !loading
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(background)
            .graphicsLayer { this.alpha = if (enabled) 1f else 0.5f }
            .then(if (clickable) Modifier.noRippleClickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color.White,
                strokeWidth = 2.dp,
            )
        } else {
            Text(text = text, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}
