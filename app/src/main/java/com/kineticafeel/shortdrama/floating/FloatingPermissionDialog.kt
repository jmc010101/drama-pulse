package com.kineticafeel.shortdrama.floating

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple

/** ReelPerks Figma 2:3227. */
@Composable
fun FloatingPermissionDialog(onNotNow: () -> Unit, onSettings: () -> Unit, onShown: () -> Unit) {
    LaunchedEffect(Unit) { onShown() }
    // Resolve above Dialog: its Android window installs a separate resource context.
    val title = stringResource(R.string.floating_permission_title)
    val message = stringResource(R.string.floating_permission_message, stringResource(R.string.app_name))
    val notNow = stringResource(R.string.floating_permission_not_now)
    val settings = stringResource(R.string.floating_permission_settings)
    Dialog(
        onDismissRequest = onNotNow,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.padding(horizontal = 30.dp)
                    .widthIn(max = 315.dp).fillMaxWidth().offset(y = (-49.5).dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xFF1E1E20))
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = title,
                        modifier = Modifier.fillMaxWidth(),
                        color = Color.White, fontSize = 18.sp, lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    )
                    Text(
                        text = message,
                        color = Color(0xFFD2D2D2), fontSize = 15.sp, lineHeight = 18.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    FloatingPermissionButton(
                        notNow, Modifier.weight(1f), false, onNotNow,
                    )
                    FloatingPermissionButton(
                        settings, Modifier.weight(1f), true, onSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingPermissionButton(text: String, modifier: Modifier, primary: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale = animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(if (pressed) 100 else 160, easing = FastOutSlowInEasing),
        label = "floatingPermissionPressScale",
    )
    val pressShade = animateFloatAsState(
        targetValue = if (pressed) 0.14f else 0f,
        animationSpec = tween(if (pressed) 100 else 160),
        label = "floatingPermissionPressShade",
    )
    Box(
        modifier = modifier.heightIn(min = 42.dp)
            .graphicsLayer { scaleX = pressScale.value; scaleY = pressScale.value }
            .clip(RoundedCornerShape(8.dp))
            .background(if (primary) ReelPerksRewardPurple else Color(0xFF39393B))
            .drawWithContent {
                drawContent()
                drawRect(Color.Black.copy(alpha = pressShade.value))
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) Color.White else Color(0xFFFFF5F5),
            fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
