package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** dev 手动单次调用，复用业务的登录会话与 report 请求；不改本地计数，不加入业务重试队列。 */
@Composable
internal fun PayoutReportDevToolsSection() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var adValueText by rememberSaveable { mutableStateOf("0.1") }
    var sending by remember { mutableStateOf(false) }
    var showAdValueDialog by rememberSaveable { mutableStateOf(false) }
    val adValue = adValueText.trim().replace(',', '.').toDoubleOrNull()
    val validAdValue = adValue != null && adValue.isFinite() && adValue > 0.0
    val accent = Color(0xFF35D6A4)

    fun showResult(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun report(type: PayoutEventType, value: Double) {
        if (sending) return
        sending = true
        val label = if (type == PayoutEventType.CONTENT_COMPLETE) "观看完成 +1" else "广告价值 +$value USD"
        showResult("$label：上报中…")
        scope.launch {
            try {
                WithdrawPayoutController.get(context).reportEvent(
                    eventType = type,
                    value = value,
                    adType = if (type == PayoutEventType.AD_COMPLETE) "dev_manual" else null,
                )
                showResult("$label：接口上报成功")
            } catch (error: CancellationException) {
                showResult("$label：请求已中断，结果未确认")
                throw error
            } catch (error: PayoutServiceException) {
                showResult(if (error.httpCode == 429) {
                    "$label：HTTP 429，服务端限频，本次未自动重试"
                } else {
                    "$label：上报失败，HTTP ${error.httpCode} / Result ${error.result ?: "—"}" +
                        error.serverMessage?.let { "\n$it" }.orEmpty()
                })
            } catch (error: Exception) {
                showResult("$label：结果未确认（${error.message ?: error.javaClass.simpleName}），请先核对日志")
            } finally {
                sending = false
            }
        }
    }

    DevSectionTitle("提现服务上报模拟")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF24242E), RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(4.dp),
            enabled = !sending,
            onClick = { report(PayoutEventType.CONTENT_COMPLETE, 0.0) },
        ) {
            Text("上报观看 +1", fontSize = 12.sp, color = if (sending) Color.Gray else accent)
        }
        TextButton(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(4.dp),
            enabled = !sending,
            onClick = { showAdValueDialog = true },
        ) {
            Text("上报广告价值", fontSize = 12.sp, color = if (sending) Color.Gray else accent)
        }
    }

    if (showAdValueDialog) {
        AlertDialog(
            onDismissRequest = { showAdValueDialog = false },
            containerColor = Color(0xFF24242E),
            titleContentColor = Color.White,
            title = { Text("上报广告价值") },
            text = {
                OutlinedTextField(
                    value = adValueText,
                    onValueChange = { adValueText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 14.sp),
                    label = { Text("单次收益（USD）") },
                    supportingText = {
                        Text(if (validAdValue) "填写单次收益，非 eCPM" else "请输入大于 0 的有限数值")
                    },
                    isError = !validAdValue,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = accent,
                        unfocusedLabelColor = Color(0xFFBFBFC8),
                        focusedBorderColor = accent,
                        cursorColor = accent,
                        focusedSupportingTextColor = Color(0xFFBFBFC8),
                        unfocusedSupportingTextColor = Color(0xFFBFBFC8),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !sending && validAdValue,
                    onClick = {
                        adValue?.takeIf { validAdValue }?.let { value ->
                            showAdValueDialog = false
                            report(PayoutEventType.AD_COMPLETE, value)
                        }
                    },
                ) { Text("确认上报") }
            },
            dismissButton = {
                TextButton(onClick = { showAdValueDialog = false }) { Text("取消") }
            },
        )
    }
}
