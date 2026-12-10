package com.samuel5945.mwbmobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 「有新版本」提示。三个出口，和桌面端一致：
 * 去下载（打开产品页）/ 以后再说（本次关掉，12 小时内不再问）/ 跳过此版本（这一版彻底不再提示）。
 *
 * 手机屏窄，按钮不塞进 AlertDialog 的左右两个槽位，改成「主按钮整行 + 两个文字按钮一行」，
 * 中文「跳过此版本」在 360dp 上也不会被挤换行。
 */
@Composable
fun UpdateDialog(
    remote: RemoteRelease,
    onOpen: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
) {
    val notes = if (I18n.isEn() && remote.notesEn.isNotEmpty()) remote.notesEn else remote.notes
    val local = UpdateChecker.localVersion()

    Dialog(
        onDismissRequest = onLater,
        properties = DialogProperties(dismissOnClickOutside = true),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 14.dp)) {
                Text(
                    text = t("有新版本 " + remote.version, "Version " + remote.version),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = buildString {
                        append(t("当前 " + local, "You have " + local))
                        if (remote.released.isNotEmpty()) {
                            append(" · ")
                            append(remote.released)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    notes.forEach { line ->
                        Text(
                            text = "· " + line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 19.sp,
                        )
                    }
                }

                Button(
                    onClick = onOpen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp),
                ) {
                    Text(t("去下载", "Download"))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onSkip) {
                        Text(
                            text = t("跳过此版本", "Skip this version"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onLater) {
                        Text(
                            text = t("以后再说", "Later"),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}
