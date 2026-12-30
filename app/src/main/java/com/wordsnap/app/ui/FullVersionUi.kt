package com.wordsnap.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wordsnap.app.R
import com.wordsnap.app.billing.FullVersion
import com.wordsnap.app.i18n.tr
import com.wordsnap.app.ui.theme.PixelRed

// 免費版的上鎖規則和「解鎖完整版」視窗

// 免費版可以玩的職業：男勇者、女魔法師、貓族
val FreeAvatars = setOf(Avatar.Hero, Avatar.Mage, Avatar.Cat)

fun Avatar.isFree(): Boolean = this in FreeAvatars

// 從職業技能變成的特殊道具（貓罐頭、王國召集令、貓咪樂譜、戰艦信號旗、呼叫空中支援、奧利哈鋼礦石、魔導書的書頁）：免費版道具屋買不到
val ItemType.isSkillItem: Boolean get() = skill != null || this == ItemType.AirSupport

// 現在是不是完整版（畫面會跟著購買結果自動更新）
@Composable
fun rememberFullVersion(): Boolean {
    val unlocked by FullVersion.unlocked.collectAsState()
    return unlocked
}

// 小鎖頭：上鎖的職業、道具、新增冒險日誌旁邊都畫這個
val IconLock = listOf(
    "................",
    ".....KKKKKK.....",
    "....KMMMMMMK....",
    "...KMK....KMK...",
    "...KMK....KMK...",
    "...KMK....KMK...",
    "..KKKKKKKKKKKK..",
    "..KYYYYYYYYYYK..",
    "..KYWYYYYYYYYK..",
    "..KYYYYKKYYYYK..",
    "..KYYYYKKYYYYK..",
    "..KYYYYYKYYYYK..",
    "..KYYYYYYYYYYK..",
    "..KHHHHHHHHHHK..",
    "..KKKKKKKKKKKK..",
    "................",
)

@Composable
fun LockIcon(modifier: Modifier = Modifier) {
    PixelArt(IconLock, ColorIconPalette, modifier.size(20.dp))
}

// 解鎖完整版：列出完整版多了什麼，可以購買或恢復購買
@Composable
fun UnlockDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val unlocked = rememberFullVersion()
    val price by FullVersion.price.collectAsState()
    val status by FullVersion.status.collectAsState()
    // 打開時順便查一次價格，關掉時把上一次的訊息清掉
    DisposableEffect(Unit) {
        FullVersion.refresh()
        onDispose { FullVersion.clearStatus() }
    }
    val working = status == FullVersion.Status.Working
    PixelAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.full_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (unlocked) {
                    Text(tr(R.string.full_thanks), style = MaterialTheme.typography.bodyMedium.readable())
                } else {
                    Text(tr(R.string.full_message), style = MaterialTheme.typography.bodyMedium.readable())
                }
                statusText(status)?.let { Text(it, color = PixelRed, style = MaterialTheme.typography.bodyMedium.readable()) }
            }
        },
        confirmButton = {
            if (unlocked) {
                RetroButton(tr(R.string.confirm), onClick = onDismiss, textStyle = MaterialTheme.typography.bodyMedium)
            } else {
                RetroButton(
                    price?.let { tr(R.string.full_buy_price, it) } ?: tr(R.string.full_buy),
                    onClick = { context.findActivityOrNull()?.let { FullVersion.buy(it) } },
                    enabled = !working,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        dismissButton = if (unlocked) {
            null
        } else {
            {
                RetroButton(
                    tr(R.string.full_restore),
                    onClick = { FullVersion.restore() },
                    enabled = !working,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
            }
        },
    )
}

private fun statusText(status: FullVersion.Status?): String? = when (status) {
    null -> null
    FullVersion.Status.Working -> tr(R.string.full_status_working)
    FullVersion.Status.Purchased -> tr(R.string.full_status_purchased)
    FullVersion.Status.Restored -> tr(R.string.full_status_restored)
    FullVersion.Status.NotFound -> tr(R.string.full_status_not_found)
    FullVersion.Status.Pending -> tr(R.string.full_status_pending)
    FullVersion.Status.Unavailable -> tr(R.string.full_status_unavailable)
    FullVersion.Status.Error -> tr(R.string.full_status_error)
}

// 遊戲設定裡的「完整版」一列：還沒買顯示解鎖按鈕，買了顯示已解鎖
@Composable
fun FullVersionRow(onOpen: () -> Unit) {
    val unlocked = rememberFullVersion()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (unlocked) {
            Text(tr(R.string.full_owned), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        } else {
            LockIcon()
            Text(tr(R.string.full_free_now), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
        RetroButton(
            tr(if (unlocked) R.string.full_details else R.string.full_unlock),
            onClick = onOpen,
            textStyle = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun Context.findActivityOrNull(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
