package com.nfctool.feature.scan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nfctool.ui.components.ConfirmActionDialog
import com.nfctool.ui.components.MonoTextPanel
import com.nfctool.ui.components.NfcTopAppBar

@Composable
fun ScanScreen(
    keyCount: String,
    progress: Int,
    progressText: String,
    scanButtonText: String,
    scanEnabled: Boolean,
    keys: String,
    log: String,
    onScan: () -> Unit,
    onRecords: () -> Unit,
    onClear: () -> Unit
) {
    var showClearConfirmation by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { NfcTopAppBar(title = "NFC M1 密钥扫描") }
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(keyCount, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(
                progress = { progress.coerceIn(0, 100) / 100f },
                modifier = Modifier.fillMaxWidth()
            )
            Text(progressText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onScan, enabled = scanEnabled, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Nfc, contentDescription = null)
                Text(scanButtonText, modifier = Modifier.padding(start = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRecords, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.History, contentDescription = null)
                    Text("扫描记录", modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = { showClearConfirmation = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Text("清空", modifier = Modifier.padding(start = 8.dp))
                }
            }
            Text("已发现密钥", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            MonoTextPanel(
                text = keys,
                emptyText = "扫描后，找到的扇区密钥会显示在这里。",
                modifier = Modifier.weight(3f)
            )
            Text("扫描日志", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            MonoTextPanel(
                text = log,
                emptyText = "等待开始扫描。",
                modifier = Modifier.weight(2f)
            )
        }
    }

    if (showClearConfirmation) {
        ConfirmActionDialog(
            title = "清空扫描结果？",
            message = "这会清空当前密钥和日志，并删除当前卡片的断点进度。",
            confirmLabel = "清空",
            onDismiss = { showClearConfirmation = false },
            onConfirm = {
                showClearConfirmation = false
                onClear()
            }
        )
    }
}
