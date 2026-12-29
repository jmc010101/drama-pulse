package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.ui.theme.RewardSurface
import com.kineticafeel.shortdrama.ui.theme.SunsetAction

private val JoinInk = Color(0xFFFFE9DA)
private val JoinAmountGradient = Brush.verticalGradient(listOf(Color(0xFFFDEAB1), Color(0xFFF9B62F)))
private val JoinCardGutter = 24.dp
private val JoinCardTop = 0.dp

@Composable
internal fun CashPoolJoinDialog(
    poolAmount: String,
    expectedPrize: String,
    onDismiss: () -> Unit,
    onViewTasks: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 343.dp + JoinCardGutter * 2).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Box(
                    Modifier.matchParentSize()
                        .padding(start = JoinCardGutter, end = JoinCardGutter, top = JoinCardTop)
                        .background(
                            RewardSurface,
                            RoundedCornerShape(22.dp),
                        ),
                )
                Column(
                    Modifier.fillMaxWidth().padding(start = JoinCardGutter, end = JoinCardGutter, bottom = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(painterResource(R.drawable.sunset_trophy), null, Modifier.padding(top = 20.dp).size(95.dp))
                    Text(stringResource(R.string.cash_pool_join_success_title), color = Color.White,
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                    val membership = stringResource(R.string.cash_pool_join_membership, poolAmount)
                    Text(
                        buildAnnotatedString {
                            val amountIndex = membership.indexOf(poolAmount)
                            if (amountIndex < 0) append(membership) else {
                                append(membership.substring(0, amountIndex))
                                withStyle(SpanStyle(color = Color(0xFFFFBF51), fontSize = 21.sp, fontWeight = FontWeight.Black)) {
                                    append(poolAmount)
                                }
                                append(membership.substring(amountIndex + poolAmount.length))
                            }
                        },
                        color = Color(0xFFFFD196), fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                        fontSize = 16.sp, lineHeight = 24.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                            .background(Color(0xFF402C29), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Text(
                        stringResource(R.string.cash_pool_join_description), color = Color(0xFFBDB2B0),
                        fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 16.dp),
                    )
                    Row(
                        Modifier.padding(horizontal = 20.dp).background(Color(0xFF402C29), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.cash_pool_join_expected_prize), color = JoinInk,
                            fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f, fill = false))
                        Text(expectedPrize, color = Color(0xFF5F290A), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(.6f, fill = false).widthIn(min = 64.dp)
                                .background(JoinAmountGradient, CircleShape).padding(horizontal = 4.dp, vertical = 3.dp))
                    }
                    Box(
                        Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp)
                            .fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(50.dp))
                            .background(SunsetAction).clickable(role = Role.Button, onClick = onViewTasks)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(R.string.cash_pool_join_view_tasks), color = Color.White,
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(AbsoluteAlignment.TopRight)
                        .absoluteOffset(x = -JoinCardGutter, y = JoinCardTop)
                        .size(48.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cd_close),
                        tint = Color.Unspecified, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}
