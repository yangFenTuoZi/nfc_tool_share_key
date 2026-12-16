package com.nfctool.feature.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nfctool.data.model.CardRecord
import com.nfctool.data.model.SectorKey
import com.nfctool.feature.export.RecordExportFormat
import com.nfctool.ui.components.ExportFormatDialog
import com.nfctool.ui.components.NfcCard
import com.nfctool.ui.components.NfcTopAppBar

@Composable
fun RecordDetailScreen(
    record: CardRecord,
    onBack: () -> Unit,
    onExport: (RecordExportFormat) -> Unit
) {
    var showExportDialog by remember { mutableStateOf(false) }
    val keys = (0 until record.sectorCount).map { sector ->
        sector to (record.sectorKeys[sector] ?: SectorKey(sector))
    }

    Scaffold(
        topBar = {
            NfcTopAppBar(
                title = "密钥详情",
                onBack = onBack,
                actionIcon = Icons.Default.SaveAlt,
                actionDescription = "导出",
                onAction = { showExportDialog = true }
            )
        }
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                NfcCard(modifier = Modifier.fillMaxWidth()) {
                    Text(record.uid, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(record.getFormattedTime(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(record.cardType, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${record.sectorCount} 个扇区 · 已找到 ${record.getFoundKeyCount()} / ${record.sectorCount * 2} 个密钥",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Text(
                    "扇区密钥",
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(keys, key = { it.first }) { (sector, key) ->
                SectorKeyItem(sector, key)
            }
        }
    }

    if (showExportDialog) {
        ExportFormatDialog(
            onDismiss = { showExportDialog = false },
            onExport = { format ->
                showExportDialog = false
                onExport(format)
            }
        )
    }
}

@Composable
private fun SectorKeyItem(sector: Int, key: SectorKey) {
    NfcCard(modifier = Modifier.fillMaxWidth()) {
        Text("扇区 $sector", style = MaterialTheme.typography.titleSmall)
        Column(
            modifier = Modifier.padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            KeyLine("A", key.keyA)
            KeyLine("B", key.keyB)
        }
    }
}

@Composable
private fun KeyLine(label: String, value: String?) {
    Row(Modifier.fillMaxWidth()) {
        Text("$label  ", style = MaterialTheme.typography.labelLarge)
        Text(
            value ?: "未找到",
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
        )
    }
}
