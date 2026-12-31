package com.simplebook.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun PermissionRequestDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Brand() },
        title = { Text("开启自动记账") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("在无障碍设置里开启「简记账 · 支付界面识别」。应用会读取支持的钱包、购物、外卖和出行应用的前台文字。结算时短暂保留金额、商家和分类，确认成交后才自动记账。")
                Spacer(Modifier.height(12.dp))
                Text("Android 14 及以上可在金额缺失时识别支付结果窗口图片。图片仅在本机处理，不保存、不上传。")
                Spacer(Modifier.height(12.dp))
                Text("可以随时在设置中关闭，也可以只手动记账。", color = SiteText)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("暂不开启") } },
        confirmButton = { Button(onClick = {
            onDismiss()
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }) { Text("去无障碍设置") } }
    )
}
