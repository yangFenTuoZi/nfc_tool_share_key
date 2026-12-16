package com.nfctool.feature.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nfctool.feature.detail.RecordDetailScreen
import com.nfctool.feature.detail.RecordDetailViewModel
import com.nfctool.feature.effect.AppEffect
import com.nfctool.feature.records.RecordsScreen
import com.nfctool.feature.records.RecordsViewModel
import com.nfctool.feature.scan.ScanScreen
import com.nfctool.feature.scan.ScanViewModel
import com.nfctool.ui.theme.NfcToolTheme

@Composable
fun NfcNavHost(
    scanViewModel: ScanViewModel,
    onEffect: (AppEffect) -> Unit
) {
    val backStack = rememberNavBackStack(ScanRoute)
    val entryDecorators = listOf(
        rememberSaveableStateHolderNavEntryDecorator(),
        rememberViewModelStoreNavEntryDecorator<NavKey>()
    )

    NfcToolTheme {
        val entries = rememberDecoratedNavEntries(
            backStack = backStack,
            entryDecorators = entryDecorators,
            entryProvider = entryProvider {
                entry<ScanRoute> {
                    ScanScreen(
                        keyCount = scanViewModel.keyCountText,
                        progress = scanViewModel.scanProgress,
                        progressText = scanViewModel.scanProgressText,
                        scanButtonText = scanViewModel.scanButtonText,
                        scanEnabled = scanViewModel.scanButtonEnabled,
                        keys = scanViewModel.keyDisplayText,
                        log = scanViewModel.logText,
                        onScan = scanViewModel::onScanButtonClick,
                        onRecords = { backStack.add(RecordsRoute) },
                        onClear = scanViewModel::clearLog
                    )
                }
                entry<RecordsRoute> {
                    val recordsViewModel: RecordsViewModel = viewModel()
                    LaunchedEffect(recordsViewModel) {
                        recordsViewModel.effects.collect(onEffect)
                    }
                    LaunchedEffect(recordsViewModel) { recordsViewModel.loadRecords() }
                    RecordsScreen(
                        records = recordsViewModel.records,
                        onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
                        onExportAll = recordsViewModel::exportAllRecords,
                        onView = { record -> backStack.add(RecordDetailRoute(record.uid)) },
                        onExport = recordsViewModel::exportRecord,
                        onDelete = recordsViewModel::deleteRecord
                    )
                }
                entry<RecordDetailRoute> { route ->
                    val detailViewModel: RecordDetailViewModel = viewModel()
                    LaunchedEffect(detailViewModel) {
                        detailViewModel.effects.collect(onEffect)
                    }
                    LaunchedEffect(route.uid) { detailViewModel.loadRecord(route.uid) }
                    val record = detailViewModel.record
                    if (record == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (detailViewModel.isLoading) {
                                CircularProgressIndicator()
                            } else {
                                Text("找不到这条记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        RecordDetailScreen(
                            record = record,
                            onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
                            onExport = { format -> detailViewModel.exportRecord(record, format) }
                        )
                    }
                }
            }
        )
        NavDisplay(
            entries = entries,
            onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
        )
    }
}
