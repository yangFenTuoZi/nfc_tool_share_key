package com.nfctool.feature.records

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nfctool.data.model.CardRecord
import com.nfctool.data.storage.CardRecordManager
import com.nfctool.feature.effect.AppEffect
import com.nfctool.feature.export.RecordExportFormat
import com.nfctool.feature.export.RecordExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class RecordsViewModel(application: Application) : AndroidViewModel(application) {

    var records by mutableStateOf<List<CardRecord>>(emptyList())
        private set

    private val appContext = application.applicationContext
    private val effectsChannel = Channel<AppEffect>(Channel.BUFFERED)
    val effects: Flow<AppEffect> = effectsChannel.receiveAsFlow()

    fun loadRecords() {
        viewModelScope.launch(Dispatchers.IO) {
            records = CardRecordManager.getAllCardRecords(appContext)
        }
    }

    fun deleteRecord(record: CardRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            if (CardRecordManager.deleteCardRecord(appContext, record.uid)) {
                records = CardRecordManager.getAllCardRecords(appContext)
                showMessage("已删除")
            } else {
                showMessage("删除失败")
            }
        }
    }

    fun exportRecord(record: CardRecord, format: RecordExportFormat) {
        viewModelScope.launch(Dispatchers.IO) {
            RecordExporter.export(appContext, record, format)?.let { effectsChannel.send(it) }
                ?: showMessage("导出失败")
        }
    }

    fun exportAllRecords() {
        viewModelScope.launch(Dispatchers.IO) {
            if (CardRecordManager.getAllCardRecords(appContext).isEmpty()) {
                showMessage("没有记录可导出")
            } else {
                RecordExporter.exportAll(appContext)?.let { effectsChannel.send(it) }
                    ?: showMessage("导出失败")
            }
        }
    }

    private fun showMessage(text: String) {
        effectsChannel.trySend(AppEffect.Message(text))
    }
}
