package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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

private val JoinInk = Color(0xFF5C23A5)
private val JoinAccent = Color(0xFF6247FF)
private val JoinAmountGradient = Brush.verticalGradient(listOf(Color(0xFFFDEAB1), Color(0xFFF9B62F)))
private val JoinCardGutter = 24.dp
private val JoinCardTop = 34.dp

@Composable
internal fun CashPoolOpenLockBadge(@DrawableRes halo: Int, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(painterResource(halo), null, Modifier.fillMaxSize())
        Image(
            painterResource(R.drawable.reward_cash_pool_open_lock), null,
            Modifier.fillMaxSize(.76f).scale(scaleX = -1f, scaleY = 1f),
        )
    }
}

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
            Box(Modifier.widthIn(max = 315.dp + JoinCardGutter * 2).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Box(
                    Modifier.matchParentSize()
                        .padding(start = JoinCardGutter, end = JoinCardGutter, top = JoinCardTop)
                        .background(
                            Brush.verticalGradient(0f to Color(0xFFC5AAFB), .53f to Color(0xFFFDFBFE)),
                            RoundedCornerShape(12.dp),
                        ),
                )
                Column(
                    Modifier.fillMaxWidth().padding(start = JoinCardGutter, end = JoinCardGutter, bottom = 11.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(155.dp), contentAlignment = Alignment.TopCenter) {
                        Image(
                            painterResource(R.drawable.reward_cash_pool_join_light), null,
                            Modifier.wrapContentHeight(Alignment.Top, unbounded = true)
                                .padding(top = 9.dp).width(260.dp).height(274.dp),
                            contentScale = ContentScale.FillBounds,
                        )
                        Image(
                            painterResource(R.drawable.reward_cash_pool_join_confetti), null,
                            Modifier.padding(top = 7.dp).width(182.dp).height(91.dp),
                        )
                        CashPoolOpenLockBadge(R.drawable.reward_cash_pool_join_halo, Modifier.size(97.dp))
                        Image(
                            painterResource(R.drawable.reward_cash_pool_join_prize), null,
                            Modifier.wrapContentHeight(Alignment.Top, unbounded = true)
                                .padding(top = 101.dp).width(211.dp).height(74.dp),
                            contentScale = ContentScale.Fit,
                        )
                        Box(Modifier.padding(top = 67.dp).width(238.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            Image(painterResource(R.drawable.reward_cash_pool_join_ribbon), null, Modifier.matchParentSize(),
                                contentScale = ContentScale.FillBounds)
                            Text(
                                stringResource(R.string.cash_pool_join_success_title), color = Color.White,
                                fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                            )
                        }
                    }
                    val membership = stringResource(R.string.cash_pool_join_membership, poolAmount)
                    Text(
                        buildAnnotatedString {
                            val amountIndex = membership.indexOf(poolAmount)
                            if (amountIndex < 0) append(membership) else {
                                append(membership.substring(0, amountIndex))
                                withStyle(SpanStyle(color = Color(0xFF8B20EA), fontSize = 21.sp, fontWeight = FontWeight.Black)) {
                                    append(poolAmount)
                                }
                                append(membership.substring(amountIndex + poolAmount.length))
                            }
                        },
                        color = Color(0xFF5D1FD7), fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                        fontSize = 16.sp, lineHeight = 24.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                            .background(Color(0xFFF0DDFD), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Text(
                        stringResource(R.string.cash_pool_join_description), color = Color(0xFF666666),
                        fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 16.dp),
                    )
                    Row(
                        Modifier.padding(horizontal = 20.dp).background(Color(0xFFF0DDFD), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.cash_pool_join_expected_prize), color = JoinInk,
                            fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f, fill = false))
                        Text(expectedPrize, color = Color(0xFF7209EC), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(.6f, fill = false).widthIn(min = 64.dp)
                                .background(JoinAmountGradient, CircleShape).padding(horizontal = 4.dp, vertical = 3.dp))
                    }
                    Box(
                        Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp)
                            .fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(10.dp))
                            .background(JoinAccent).clickable(role = Role.Button, onClick = onViewTasks)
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
                        // Figma centers the artwork 12 dp left and 11 dp below the card corner.
                        .absoluteOffset(x = 12.dp - JoinCardGutter, y = JoinCardTop + 11.dp - 24.dp)
                        .size(48.dp),
                ) {
                    Icon(painterResource(R.drawable.reward_cash_pool_join_close), stringResource(R.string.cd_close),
                        tint = Color.Unspecified, modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}
