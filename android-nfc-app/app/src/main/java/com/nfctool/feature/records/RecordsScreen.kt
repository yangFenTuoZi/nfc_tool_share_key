package com.nfctool.feature.records

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nfctool.data.model.CardRecord
import com.nfctool.feature.export.RecordExportFormat
import com.nfctool.ui.components.ConfirmActionDialog
import com.nfctool.ui.components.ExportFormatDialog
import com.nfctool.ui.components.NfcCard
import com.nfctool.ui.components.NfcTopAppBar

@Composable
fun RecordsScreen(
    records: List<CardRecord>,
    onBack: () -> Unit,
    onExportAll: () -> Unit,
    onView: (CardRecord) -> Unit,
    onExport: (CardRecord, RecordExportFormat) -> Unit,
    onDelete: (CardRecord) -> Unit
) {
    var exportTarget by remember { mutableStateOf<CardRecord?>(null) }
    var deleteTarget by remember { mutableStateOf<CardRecord?>(null) }

    Scaffold(
        topBar = {
            NfcTopAppBar(
                title = "扫描记录",
                onBack = onBack,
                actionIcon = Icons.Default.SaveAlt,
                actionDescription = "导出全部",
                onAction = onExportAll
            )
        }
    ) { insets ->
        if (records.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(insets).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("暂无扫描记录", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text("扫描卡片后，记录会显示在这里。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(insets),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        "共 ${records.size} 条记录",
                        modifier = Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(records, key = CardRecord::uid) { record ->
                    RecordListItem(
                        record = record,
                        onView = { onView(record) },
                        onExport = { exportTarget = record },
                        onDelete = { deleteTarget = record }
                    )
                }
            }
        }
    }

    exportTarget?.let { record ->
        ExportFormatDialog(
            onDismiss = { exportTarget = null },
            onExport = { format ->
                exportTarget = null
                onExport(record, format)
            }
        )
    }
    deleteTarget?.let { record ->
        ConfirmActionDialog(
            title = "删除记录？",
            message = "确定删除卡片 ${record.uid} 的记录吗？此操作不可撤销。",
            confirmLabel = "删除",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                onDelete(record)
            }
        )
    }
}

@Composable
private fun RecordListItem(
    record: CardRecord,
    onView: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val foundCount = record.getFoundKeyCount()
    val totalKeys = record.sectorCount * 2
    val complete = record.isComplete || record.isFullyScanned()
    val progress = if (totalKeys > 0) foundCount.toFloat() / totalKeys else 0f

    NfcCard(contentPadding = 0.dp) {
        Column {
            ListItem(
                supportingContent = { Text("${record.cardType} · ${record.getFormattedTime()}") },
                trailingContent = {
                    Text(
                        if (complete) "已完成" else "未完成",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                    )
                },
                colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Text(record.uid, style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("已找到 $foundCount / $totalKeys 个密钥", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onView) { Text("详情") }
                    TextButton(onClick = onExport) { Text("导出") }
                    TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}
