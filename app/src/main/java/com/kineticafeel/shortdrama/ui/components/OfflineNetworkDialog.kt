package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardCardTint
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple
import com.kineticafeel.shortdrama.ui.theme.SheetBg
import com.kineticafeel.shortdrama.ui.theme.ScrimBlack70

private val OfflineTextSecondary = Color(0xFFB7B7B7)
private val DialogLift = (-72).dp
private val ButtonHeight = 42.dp

@Composable
fun OfflineNetworkDialog(
    title: String,
    message: String,
    confirmText: String,
    checking: Boolean = false,
    retryMessage: String?,
    onConfirm: () -> Unit,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ScrimBlack70),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 30.dp)
                    .offset(y = DialogLift)
                    .widthIn(max = 315.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SheetBg)
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(ReelPerksRewardPurple),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "!",
                        color = Color.White,
                        fontSize = 34.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = message,
                    color = OfflineTextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (retryMessage != null) {
                    Text(
                        text = retryMessage,
                        color = ReelPerksRewardCardTint,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(2.dp))
                OfflineConfirmButton(
                    text = confirmText,
                    checking = checking,
                    onClick = onConfirm,
                )
            }
        }
    }
}

@Composable
private fun OfflineConfirmButton(
    text: String,
    checking: Boolean,
    onClick: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(ButtonHeight),
        contentAlignment = Alignment.Center,
    ) {
        val buttonWidth = animateDpAsState(
            targetValue = if (checking) ButtonHeight else maxWidth,
            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
            label = "offlineButtonWidth",
        )

        Box(
            modifier = Modifier
                .width(buttonWidth.value)
                .height(ButtonHeight)
                .clip(RoundedCornerShape(100))
                .background(ReelPerksRewardPurple)
                .then(if (checking) Modifier else Modifier.noRippleClickable(onClick = onClick)),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = checking,
                animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
                label = "offlineButtonContent",
            ) { loading ->
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(
                        text = text,
                        color = Color.White,
                        fontSize = 16.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
