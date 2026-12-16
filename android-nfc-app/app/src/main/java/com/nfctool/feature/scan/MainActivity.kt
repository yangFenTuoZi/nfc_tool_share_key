package com.nfctool.feature.scan

import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nfctool.feature.effect.AppEffect
import com.nfctool.feature.navigation.NfcNavHost
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private val scanViewModel: ScanViewModel by viewModels()
    private var nfcAdapter: NfcAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        if (nfcAdapter == null) {
            Toast.makeText(this, "设备不支持 NFC", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        setContent { NfcNavHost(scanViewModel, ::handleEffect) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                scanViewModel.effects.collect(::handleEffect)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val adapter = nfcAdapter ?: return
        scanViewModel.updateNfcEnabled(adapter.isEnabled)
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        val extras = Bundle().apply {
            putLong(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 2000L)
        }
        adapter.enableReaderMode(this, scanViewModel, flags, extras)
    }

    override fun onPause() {
        if (!scanViewModel.isScanningNow) nfcAdapter?.disableReaderMode(this)
        super.onPause()
    }

    private fun handleEffect(effect: AppEffect) {
        when (effect) {
            is AppEffect.Message -> Toast.makeText(this, effect.text, Toast.LENGTH_SHORT).show()
            is AppEffect.Share -> share(effect)
        }
    }

    private fun share(effect: AppEffect.Share) {
        try {
            val file = File(cacheDir, effect.fileName).apply {
                effect.text?.let(::writeText)
                effect.bytes?.let(::writeBytes)
            }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = effect.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, effect.subject)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "导出记录"))
        } catch (error: Exception) {
            val text = effect.text
            if (text != null) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                    putExtra(Intent.EXTRA_SUBJECT, effect.subject)
                }
                startActivity(Intent.createChooser(intent, "导出记录"))
            } else {
                Toast.makeText(this, "导出失败：${error.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
