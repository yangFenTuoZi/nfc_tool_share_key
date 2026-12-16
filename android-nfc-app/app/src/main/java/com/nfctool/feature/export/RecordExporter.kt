package com.nfctool.feature.export

import android.content.Context
import com.nfctool.data.model.CardRecord
import com.nfctool.data.storage.CardRecordManager
import com.nfctool.feature.effect.AppEffect

object RecordExporter {
    fun export(context: Context, record: CardRecord, format: RecordExportFormat): AppEffect.Share? =
        when (format) {
            RecordExportFormat.JSON -> CardRecordManager.exportAsJson(context, record.uid)
                ?.let { shareText("card_${record.uid}.json", it) }
            RecordExportFormat.TEXT -> CardRecordManager.exportAsText(context, record.uid)
                ?.let { shareText("card_${record.uid}.txt", it) }
            RecordExportFormat.MFD -> CardRecordManager.exportAsMfd(context, record.uid)
                ?.let {
                    AppEffect.Share(
                        fileName = "card_${record.uid}.mfd",
                        mimeType = "application/octet-stream",
                        subject = "NFC 卡片 MFD 数据",
                        bytes = it
                    )
                }
        }

    fun exportAll(context: Context): AppEffect.Share? =
        CardRecordManager.exportAllAsJson(context)?.let { shareText("all_card_records.json", it) }

    private fun shareText(fileName: String, content: String) = AppEffect.Share(
        fileName = fileName,
        mimeType = "text/plain",
        subject = "NFC 卡片密钥记录",
        text = content
    )
}
