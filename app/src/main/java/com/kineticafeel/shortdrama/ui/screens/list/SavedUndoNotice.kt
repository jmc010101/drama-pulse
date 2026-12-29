package com.kineticafeel.shortdrama.ui.screens.list

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.data.EngagementRepository
import com.kineticafeel.shortdrama.data.db.PendingFavoriteRemoval
import com.kineticafeel.shortdrama.ui.theme.ReelPerksTabActive
import com.kineticafeel.shortdrama.ui.theme.SheetBg
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10
import kotlinx.coroutines.delay

@Composable
internal fun SavedUndoNotice(
    pending: List<PendingFavoriteRemoval>,
    onUndo: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pending) {
        now = System.currentTimeMillis()
        while (pending.any { it.deadline > now }) {
            delay(50)
            now = System.currentTimeMillis()
        }
    }
    val latest = pending.lastOrNull { it.deadline > now }
    AnimatedContent(
        targetState = latest,
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = {
            (fadeIn(tween(240)) + slideInVertically(tween(240, easing = LinearOutSlowInEasing)) { it / 4 }) togetherWith
                (fadeOut(tween(160)) + slideOutVertically(tween(160, easing = FastOutLinearInEasing)) { it / 4 })
        },
        label = "savedUndoNotice",
    ) { entry ->
        if (entry != null) {
            val remaining = (entry.deadline - now).coerceAtLeast(0)
            val seconds = ((remaining + 999) / 1_000).coerceAtLeast(1).toInt()
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SheetBg,
                contentColor = TextPrimary,
                border = BorderStroke(1.dp, WhiteAlpha10),
                shadowElevation = 16.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.saved_removed),
                            modifier = Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp,
                        )
                        // Keep the text row compact; TextButton's minimum height adds excess
                        // space above the label. Clickable retains the expanded touch target.
                        Text(
                            stringResource(R.string.saved_undo_countdown, stringResource(R.string.saved_undo), seconds),
                            color = ReelPerksTabActive, fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp, lineHeight = 20.sp,
                            modifier = Modifier
                                .clickable(enabled = remaining > 0, role = Role.Button) { onUndo(entry.dramaId) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (remaining.toFloat() / EngagementRepository.FAVORITE_UNDO_MILLIS).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = ReelPerksTabActive, trackColor = WhiteAlpha10,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
        }
    }
}
