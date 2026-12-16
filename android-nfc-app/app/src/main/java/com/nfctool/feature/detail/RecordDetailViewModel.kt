package com.nfctool.feature.detail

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

class RecordDetailViewModel(application: Application) : AndroidViewModel(application) {

    var record by mutableStateOf<CardRecord?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    private val appContext = application.applicationContext
    private val effectsChannel = Channel<AppEffect>(Channel.BUFFERED)
    val effects: Flow<AppEffect> = effectsChannel.receiveAsFlow()

    fun loadRecord(uid: String) {
        record = null
        isLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            record = CardRecordManager.getCardRecord(appContext, uid)
            isLoading = false
            if (record == null) showMessage("记录不存在")
        }
    }

    fun exportRecord(record: CardRecord, format: RecordExportFormat) {
        viewModelScope.launch(Dispatchers.IO) {
            RecordExporter.export(appContext, record, format)?.let { effectsChannel.send(it) }
                ?: showMessage("导出失败")
        }
    }

    private fun showMessage(text: String) {
        effectsChannel.trySend(AppEffect.Message(text))
    }
}
