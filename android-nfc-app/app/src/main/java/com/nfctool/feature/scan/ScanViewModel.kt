package com.nfctool.feature.scan

import android.app.Application
import android.content.Context
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.MifareClassic
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nfctool.data.model.SectorKey
import com.nfctool.data.storage.CardRecordManager
import com.nfctool.feature.effect.AppEffect
import com.nfctool.util.VibratorFeedback
import com.nfctool.util.vibratorFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

private const val CHUNK_SIZE = 2000 // 每块密钥数量
private const val CARD_TIMEOUT = 3000L // 卡片丢失超时

class ScanViewModel(application: Application) : AndroidViewModel(application), NfcAdapter.ReaderCallback {

    private data class KeyCandidate(val hex: String, val bytes: ByteArray)

    var keyCountText by mutableStateOf("密钥库: 统计中...")
        private set
    var scanProgress by mutableIntStateOf(0)
        private set
    var scanProgressText by mutableStateOf("准备就绪")
        private set
    var scanButtonText by mutableStateOf("开始扫描")
        private set
    var scanButtonEnabled by mutableStateOf(true)
        private set
    var keyDisplayText by mutableStateOf("")
        private set
    var logText by mutableStateOf("")
        private set
    private val applicationContext = application.applicationContext
    private var nfcEnabled = false
    private val isScanning = AtomicBoolean(false)
    private val isLoading = AtomicBoolean(false)
    private val isWaitingForCard = AtomicBoolean(false)
    private val cardLostDetected = AtomicBoolean(false)
    private val cardLossHandled = AtomicBoolean(false)
    private var scanJob: Job? = null
    private var cardMonitorJob: Job? = null

    // 当前扫描的卡片UID和最后一次检测到的Tag（用于卡片重连）
    private var currentCardUid: String? = null
    private var currentCardType: String? = null
    private var currentSectorCount: Int = 0
    private var lastTag: Tag? = null

    // 震动和声音
    private var vibrator: VibratorFeedback? = null
    private val _effects = Channel<AppEffect>(Channel.BUFFERED)
    val effects: Flow<AppEffect> = _effects.receiveAsFlow()

    // 密钥总数（用于显示）
    private var totalKeyCount = 0
    private var isKeysLoaded = false


    // 常用密钥优先测试
    private val priorityKeys = listOf(
        "FFFFFFFFFFFF",  // 出厂默认
        "A0A1A2A3A4A5",  // 常见公共交通
        "B0B1B2B3B4B5",
        "D3F7D3F7D3F7",  // NDEF
        "000000000000",
        "112233445566",
        "123456789ABC",
        "ABCDEF123456"
    )
    private val priorityKeySet = priorityKeys.toHashSet()

    // 存储找到的密钥
    private val foundKeys = mutableMapOf<Int, SectorKey>()

    // 已测试的密钥块索引（用于断点续扫）
    private val testedChunkIndex = AtomicInteger(0)

    // 卡片丢失检测
    @Volatile
    private var lastCardCheckTime = 0L

    init {
        initSoundAndVibrate()
        countKeys()
    }

    // NfcAdapter.ReaderCallback 实现
    override fun onTagDiscovered(tag: Tag) {
        Log.d("NfcTool", "onTagDiscovered called!")
        lastCardCheckTime = System.currentTimeMillis()

        runOnMainThread {
            processTag(tag)
        }
    }

    val isScanningNow: Boolean get() = isScanning.get()

    fun updateNfcEnabled(enabled: Boolean) {
        nfcEnabled = enabled
    }

    private fun showMessage(text: String) {
        _effects.trySend(AppEffect.Message(text))
    }

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            viewModelScope.launch(Dispatchers.Main) { action() }
        }
    }

    private fun initSoundAndVibrate() {
        vibrator = vibratorFeedback(applicationContext)
    }

    fun onScanButtonClick() {
        if (isScanning.get()) {
            stopScan()
        } else if (!isKeysLoaded) {
            showMessage("密钥库加载中，请稍候...")
        } else if (!nfcEnabled) {
            showMessage("请先开启NFC功能")
        } else if (isWaitingForCard.get()) {
            isWaitingForCard.set(false)
            scanButtonText = "开始扫描"
            appendLog("已取消等待")
        } else {
            isWaitingForCard.set(true)
            scanButtonText = "等待刷卡..."
            appendLog("请将M1卡靠近手机背面...")
        }
    }

    fun clearLog() {
        logText = ""
        foundKeys.clear()
        updateKeyDisplay()
        currentCardUid?.let(::clearSavedProgress)
    }

    // ============ 扫描记录存储 ============

    private fun getPrefs() = applicationContext.getSharedPreferences("nfc_scan_records", Context.MODE_PRIVATE)

    private fun saveProgress(uid: String, sectorKeys: Map<Int, SectorKey>, chunkIdx: Int) {
        val json = JSONObject().apply {
            put("chunkIndex", chunkIdx)
            val keysJson = JSONObject()
            sectorKeys.forEach { (sector, key) ->
                val keyJson = JSONObject()
                keyJson.put("keyA", key.keyA ?: "")
                keyJson.put("keyB", key.keyB ?: "")
                keysJson.put(sector.toString(), keyJson)
            }
            put("keys", keysJson)
        }
        getPrefs().edit { putString("card_$uid", json.toString()) }
        Log.d("NfcTool", "Saved progress for card $uid: chunk=$chunkIdx")
    }

    private fun loadProgress(uid: String): Pair<Map<Int, SectorKey>, Int>? {
        val jsonStr = getPrefs().getString("card_$uid", null) ?: return null

        return try {
            val json = JSONObject(jsonStr)
            val chunkIdx = json.getInt("chunkIndex")
            val keysJson = json.getJSONObject("keys")
            val sectorKeys = mutableMapOf<Int, SectorKey>()

            keysJson.keys().forEach { sectorStr ->
                val sector = sectorStr.toInt()
                val keyJson = keysJson.getJSONObject(sectorStr)
                val sectorKey = SectorKey(sector)
                val keyA = keyJson.getString("keyA")
                val keyB = keyJson.getString("keyB")
                if (keyA.isNotEmpty()) sectorKey.keyA = keyA
                if (keyB.isNotEmpty()) sectorKey.keyB = keyB
                sectorKeys[sector] = sectorKey
            }

            Log.d("NfcTool", "Loaded progress for card $uid: chunk=$chunkIdx, keys=${sectorKeys.size}")
            Pair(sectorKeys, chunkIdx)
        } catch (e: Exception) {
            Log.e("NfcTool", "Failed to load progress", e)
            null
        }
    }

    private fun clearSavedProgress(uid: String) {
        getPrefs().edit {remove("card_$uid")}
        Log.d("NfcTool", "Cleared progress for card $uid")
    }

    // ============ 密钥库 ============

    private fun countKeys() {
        if (isLoading.getAndSet(true)) return

        viewModelScope.launch {
            try {
                withContext(Dispatchers.Main) {
                    appendLog("正在统计密钥库...")
                }

                val count = withContext(Dispatchers.IO) {
                    var keyCount = priorityKeys.size
                    try {
                        val inputStream = applicationContext.assets.open("keys.txt")
                        val reader = BufferedReader(InputStreamReader(inputStream))
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val key = line?.trim()?.uppercase()
                            if (!key.isNullOrBlank() && key.length == 12) {
                                keyCount++
                            }
                        }
                        reader.close()
                    } catch (e: Exception) {
                        Log.e("NfcTool", "读取密钥文件失败", e)
                    }
                    keyCount
                }

                totalKeyCount = count
                isKeysLoaded = true

                withContext(Dispatchers.Main) {
                    keyCountText = "密钥库: $totalKeyCount 个密钥"
                    appendLog("密钥库统计完成: $totalKeyCount 个密钥，分块大小: $CHUNK_SIZE")
                }

            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    appendLog("密钥库统计失败: ${e.message}")
                    keyCountText = "密钥库: 加载失败"
                }
            } finally {
                isLoading.set(false)
            }
        }
    }

    private inner class KeyChunkReader(startChunkIndex: Int) : Closeable {
        private val reader = BufferedReader(InputStreamReader(applicationContext.assets.open("keys.txt")))
        private var fileKeyIndex = 0

        init {
            val startFileIndex = (startChunkIndex * CHUNK_SIZE - priorityKeys.size).coerceAtLeast(0)
            while (fileKeyIndex < startFileIndex) {
                if (readValidKey() == null) break
            }
        }

        fun load(chunkIndex: Int): List<KeyCandidate> {
            val chunk = ArrayList<String>(CHUNK_SIZE)
            if (chunkIndex == 0) chunk.addAll(priorityKeys)

            val fileEndIndex = (chunkIndex + 1) * CHUNK_SIZE - priorityKeys.size
            while (fileKeyIndex < fileEndIndex) {
                val key = readValidKey() ?: break
                if (key !in priorityKeySet) chunk.add(key)
            }

            return chunk.map { KeyCandidate(it, hexToBytes(it)) }
        }

        private fun readValidKey(): String? {
            while (true) {
                val line = reader.readLine() ?: return null
                val key = line.trim().uppercase()
                if (key.length == 12 && key.isNotBlank()) {
                    fileKeyIndex++
                    return key
                }
            }
        }

        override fun close() = reader.close()
    }

    private fun getTotalChunks(): Int {
        return (totalKeyCount + CHUNK_SIZE - 1) / CHUNK_SIZE
    }

    override fun onCleared() {
        vibrator?.release()
        vibrator = null
        scanJob?.cancel()
        cardMonitorJob?.cancel()
    }

    // ============ 卡片处理 ============

    private fun processTag(tag: Tag) {
        lastCardCheckTime = System.currentTimeMillis()

        if (!isWaitingForCard.get() && !isScanning.get()) {
            appendLog("请先点击\"开始扫描\"按钮")
            return
        }

        val uid = tag.id?.let { bytesToHex(it) } ?: "未知"
        val techList = tag.techList.joinToString(", ")
        Log.d("NfcTool", "Tag UID: $uid, TechList: $techList")

        val mifareClassic = MifareClassic.get(tag)
        if (mifareClassic == null) {
            appendLog("检测到卡片，但非Mifare Classic卡")
            appendLog("UID: $uid")
            appendLog("支持的技术: $techList")
            return
        }

        // 卡片在扫描中重新靠近（卡片丢失后重新检测到）
        if (!isScanning.get() && currentCardUid == uid && cardLostDetected.get()) {
            Log.d("NfcTool", "Card reconnect detected, resuming scan...")
            cardLostDetected.set(false)
            lastCardCheckTime = System.currentTimeMillis()
            lastTag = tag
            isWaitingForCard.set(false)
            // 重置扫描状态以便重新启动扫描
            isScanning.set(false)
            appendLog("卡片重新检测到，继续扫描...")
            // 从新Tag获取MifareClassic继续扫描
            val freshMifare = MifareClassic.get(tag)
            if (freshMifare != null) {
                startKeyCracking(freshMifare)
            } else {
                appendLog("非Mifare Classic卡，无法继续扫描")
                onCardLost()
            }
            return
        }

        // 如果是正在扫描中的同一张卡（正常保持中），更新时间戳即可
        if (isScanning.get() && currentCardUid == uid) {
            lastCardCheckTime = System.currentTimeMillis()
            return
        }

        vibrator?.playDetectionFeedback()
        isWaitingForCard.set(false)
        currentCardUid = uid
        currentCardType = getMifareType(mifareClassic.type)
        currentSectorCount = mifareClassic.sectorCount

        appendLog("══════════════════════════════")
        appendLog("检测到M1卡: $uid")
        appendLog("类型: $currentCardType")
        appendLog("扇区数: $currentSectorCount")
        appendLog("总块数: ${mifareClassic.blockCount}")

        // 检查是否有保存的进度
        val savedProgress = loadProgress(uid)
        if (savedProgress != null) {
            val (_, savedChunk) = savedProgress
            appendLog("发现上次扫描记录，将从第 ${savedChunk + 1} 块继续")
        }

        appendLog("══════════════════════════════")

        startKeyCracking(mifareClassic)
    }

    private fun startCardMonitor() {
        cardMonitorJob?.cancel()
        cardMonitorJob = viewModelScope.launch {
            while (isScanning.get() && !cardLostDetected.get()) {
                delay(500.milliseconds)
                val elapsed = System.currentTimeMillis() - lastCardCheckTime
                if (lastCardCheckTime > 0 && elapsed > CARD_TIMEOUT) {
                    onCardLost()
                    break
                }
            }
        }
    }

    private fun onCardLost() {
        if (!cardLossHandled.compareAndSet(false, true)) return
        Log.d("NfcTool", "onCardLost called, cardLostDetected=${cardLostDetected.get()}")

        // 设置标志位
        cardLostDetected.set(true)

        // 停止扫描循环
        isScanning.set(false)
        cardMonitorJob?.cancel()
        scanJob?.cancel(CancellationException("NFC 卡片已离开"))

        // 保存未完成的卡片记录
        currentCardUid?.let { uid ->
            currentCardType?.let { cardType ->
                CardRecordManager.saveCardRecord(
                    applicationContext,
                    uid,
                    cardType,
                    currentSectorCount,
                    foundKeys.toMap()
                )
            }
        }

        runOnMainThread {
            vibrator?.playErrorFeedback()
            appendLog("卡片已离开，扫描暂停")
            appendLog("请重新靠近卡片继续扫描")

            // 保存当前进度，从当前块继续
            currentCardUid?.let { uid ->
                val currentChunk = testedChunkIndex.get()
                saveProgress(uid, foundKeys, currentChunk)
                appendLog("进度已保存（将从块 ${currentChunk + 1} 继续）")
            }

            isWaitingForCard.set(true) // 等待重新刷卡
            scanButtonText = "等待刷卡..."
            scanButtonEnabled = true
            keyCountText = "卡片已离开 | 点击取消"
            scanProgressText = "等待重新刷卡..."
        }
    }

    private fun startKeyCracking(mifareClassic: MifareClassic) {
        if (!isKeysLoaded) {
            appendLog("密钥库未加载完成，请稍候...")
            return
        }

        if (isScanning.getAndSet(true)) {
            appendLog("正在扫描中，请稍候...")
            return
        }

        Log.d("NfcTool", "startKeyCracking: starting scan")

        // 重置卡片丢失检测
        cardLostDetected.set(false)
        cardLossHandled.set(false)
        lastCardCheckTime = System.currentTimeMillis()
        startCardMonitor()

        val uid = currentCardUid ?: "unknown"
        val sectorCount = mifareClassic.sectorCount

        // 加载保存的进度
        val savedProgress = loadProgress(uid)
        var startChunkIndex = 0

        if (savedProgress != null) {
            val (savedKeys, savedChunk) = savedProgress
            foundKeys.clear()
            foundKeys.putAll(savedKeys)
            startChunkIndex = savedChunk
            testedChunkIndex.set(savedChunk)
        } else {
            foundKeys.clear()
            for (sector in 0 until sectorCount) {
                foundKeys[sector] = SectorKey(sector)
            }
            testedChunkIndex.set(0)
        }

        updateKeyDisplay()
        scanButtonText = "停止扫描"
        scanButtonEnabled = true

        scanJob = viewModelScope.launch(Dispatchers.IO) {
            var keyChunkReader: KeyChunkReader? = null
            try {
                keyChunkReader = KeyChunkReader(startChunkIndex)
                // 先连接卡片
                Log.d("NfcTool", "Attempting to connect Mifare...")
                try {
                    mifareClassic.connect()
                    Log.d("NfcTool", "Mifare connected successfully, isConnected=${mifareClassic.isConnected}")
                } catch (e: Exception) {
                    Log.e("NfcTool", "Failed to connect Mifare: ${e.message}", e)
                    cardLostDetected.set(true)
                    withContext(Dispatchers.Main) {
                        appendLog("连接卡片失败: ${e.message}")
                        onCardLost()
                    }
                    return@launch
                }

                // 再次检查连接状态
                if (!mifareClassic.isConnected) {
                    Log.e("NfcTool", "Mifare not connected after connect() call")
                    cardLostDetected.set(true)
                    withContext(Dispatchers.Main) {
                        appendLog("连接卡片失败: 连接状态异常")
                        onCardLost()
                    }
                    return@launch
                }

                Log.d("NfcTool", "Starting main scan loop, isScanning=${isScanning.get()}, cardLostDetected=${cardLostDetected.get()}")

                val totalChunks = getTotalChunks()
                var testedCount = 0
                val startTime = System.currentTimeMillis()
                var lastProgressUpdateTime = 0L

                // 使用标签便于卡片断开时跳出所有循环
                mainLoop@ for (chunkIndex in startChunkIndex until totalChunks) {
                    currentCoroutineContext().ensureActive()
                    // 卡片断开后立即停止
                    if (cardLostDetected.get() || !isScanning.get()) {
                        Log.d("NfcTool", "Breaking mainLoop: cardLostDetected=${cardLostDetected.get()}, isScanning=${isScanning.get()}")
                        break@mainLoop
                    }

                    testedChunkIndex.set(chunkIndex)

                    // 先加载密钥块（IO操作），再更新UI
                    Log.d("NfcTool", "Loading key chunk ${chunkIndex + 1}/$totalChunks")
                    val keyChunk = keyChunkReader.load(chunkIndex)
                    Log.d("NfcTool", "Loaded ${keyChunk.size} keys for chunk ${chunkIndex + 1}")

                    // 使用主线程更新界面状态。
                    runOnMainThread {
                        appendLog("加载密钥块 ${chunkIndex + 1}/$totalChunks... (${keyChunk.size} 个密钥)")
                    }

                    Log.d("NfcTool", "Starting sector loop, sectorCount=$sectorCount, keyChunk.size=${keyChunk.size}")

                    sectorLoop@ for (sector in 0 until sectorCount) {
                        // 卡片断开后立即停止
                        if (cardLostDetected.get() || !isScanning.get()) {
                            Log.d("NfcTool", "Breaking at sector loop start: cardLostDetected=${cardLostDetected.get()}, isScanning=${isScanning.get()}")
                            break@mainLoop
                        }

                        val sectorKey = foundKeys[sector]!!

                        if (sectorKey.keyA != null && sectorKey.keyB != null) {
                            continue@sectorLoop
                        }

                        keyLoop@ for ((hex, bytes) in keyChunk) {
                            currentCoroutineContext().ensureActive()
                            // 卡片断开后立即停止
                            if (cardLostDetected.get() || !isScanning.get()) {
                                break@mainLoop
                            }

                            // 更新卡片检测时间
                            lastCardCheckTime = System.currentTimeMillis()

                            val progressUpdateTime = System.currentTimeMillis()
                            if (progressUpdateTime - lastProgressUpdateTime >= 500) {
                                lastProgressUpdateTime = progressUpdateTime
                                val elapsed = (System.currentTimeMillis() - startTime) / 1000
                                val speed = if (elapsed > 0) testedCount / elapsed else 0
                                val foundCount = foundKeys.count { it.value.keyA != null || it.value.keyB != null }
                                val progressPercent = ((chunkIndex + 1) * 100 / totalChunks)

                                runOnMainThread {
                                    scanProgress = progressPercent
                                    scanProgressText = "块 ${chunkIndex + 1}/$totalChunks | 扇区 $sector | 速度: ${speed}次/秒 | 已找到: $foundCount/$sectorCount"
                                }
                            }

                            if (sectorKey.keyA == null) {
                                testedCount++
                                lastCardCheckTime = System.currentTimeMillis()
                                val result = testKey(mifareClassic, sector, bytes, true)
                                currentCoroutineContext().ensureActive()
                                when (result) {
                                    KeyTestResult.Success -> {
                                        sectorKey.keyA = hex
                                        runOnMainThread {
                                            appendLog("✓ 扇区$sector 密钥A: $hex")
                                            updateKeyDisplay()
                                        }
                                        saveProgress(uid, foundKeys, chunkIndex)
                                    }
                                    KeyTestResult.CardLost -> {
                                        Log.d("NfcTool", "CardLost detected in keyA test, breaking mainLoop")
                                        break@mainLoop
                                    }
                                    KeyTestResult.Failed -> {}
                                }
                            }

                            // 卡片断开后立即停止
                            if (cardLostDetected.get() || !isScanning.get()) {
                                Log.d("NfcTool", "Breaking mainLoop after keyA: cardLostDetected=${cardLostDetected.get()}, isScanning=${isScanning.get()}")
                                break@mainLoop
                            }

                            if (sectorKey.keyB == null) {
                                testedCount++
                                lastCardCheckTime = System.currentTimeMillis()
                                val result = testKey(mifareClassic, sector, bytes, false)
                                currentCoroutineContext().ensureActive()
                                when (result) {
                                    KeyTestResult.Success -> {
                                        sectorKey.keyB = hex
                                        runOnMainThread {
                                            appendLog("✓ 扇区$sector 密钥B: $hex")
                                            updateKeyDisplay()
                                        }
                                        saveProgress(uid, foundKeys, chunkIndex)
                                    }
                                    KeyTestResult.CardLost -> {
                                        Log.d("NfcTool", "CardLost detected in keyB test, breaking mainLoop")
                                        break@mainLoop
                                    }
                                    KeyTestResult.Failed -> {}
                                }
                            }

                            if (sectorKey.keyA != null && sectorKey.keyB != null) {
                                break@keyLoop
                            }
                        }
                    }

                    // 每完成一块保存一次进度
                    saveProgress(uid, foundKeys, chunkIndex + 1)
                    currentCoroutineContext().ensureActive()

                    // 卡片断开后立即停止
                    if (cardLostDetected.get() || !isScanning.get()) {
                        Log.d("NfcTool", "Breaking mainLoop after chunk: cardLostDetected=${cardLostDetected.get()}, isScanning=${isScanning.get()}")
                        break@mainLoop
                    }

                    // 更新进度
                    val elapsed = (System.currentTimeMillis() - startTime) / 1000
                    val speed = if (elapsed > 0) testedCount / elapsed else 0
                    val foundCount = foundKeys.count { it.value.keyA != null || it.value.keyB != null }
                    runOnMainThread {
                        val progress = ((chunkIndex + 1) * 100 / totalChunks)
                        scanProgress = progress
                        scanProgressText = "块 ${chunkIndex + 1}/$totalChunks | 速度: ${speed}次/秒 | 已找到: $foundCount/$sectorCount"
                    }

                    val allFound = foundKeys.all { it.value.keyA != null && it.value.keyB != null }
                    if (allFound) {
                        runOnMainThread {
                            appendLog("所有扇区密钥已找到，提前结束扫描")
                        }
                        // 扫描完成，清除保存的记录
                        clearSavedProgress(uid)
                        break
                    }
                }

                currentCoroutineContext().ensureActive()
                Log.d("NfcTool", "Scan loop ended, cardLostDetected=${cardLostDetected.get()}")

                // 处理扫描结束后的状态
                if (cardLostDetected.get()) {
                    // 卡片断开，调用 onCardLost 更新 UI
                    onCardLost()
                } else {
                    // 正常扫描完成，保存卡片记录
                    val cardType = getMifareType(mifareClassic.type)
                    CardRecordManager.saveCardRecord(
                        applicationContext,
                        uid,
                        cardType,
                        sectorCount,
                        foundKeys.toMap()
                    )

                    val totalTime = (System.currentTimeMillis() - startTime) / 1000
                    runOnMainThread {
                        appendLog("══════════════════════════════")
                        appendLog("扫描完成!")
                        appendLog("共找到 ${foundKeys.count { it.value.keyA != null || it.value.keyB != null }} 个扇区密钥")
                        appendLog("耗时: ${totalTime}秒")
                        appendLog("记录已保存")
                        scanButtonText = "开始扫描"
                        scanButtonEnabled = true
                        scanProgress = 100
                        keyCountText = "密钥库: $totalKeyCount 个密钥"
                        scanProgressText = "扫描完成 ✓"
                    }
                }

            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Log.e("NfcTool", "读取密钥库失败", e)
                cardLostDetected.set(false)
                isScanning.set(false)
                currentCardUid?.let { currentUid ->
                    saveProgress(currentUid, foundKeys, testedChunkIndex.get())
                }
                runOnMainThread {
                    scanButtonText = "开始扫描"
                    scanButtonEnabled = true
                    appendLog("读取密钥库失败，扫描已停止并保存进度: ${e.message}")
                }
            } catch (e: Exception) {
                Log.e("NfcTool", "Exception in scan coroutine", e)
                cardLostDetected.set(true)
                onCardLost()
            } finally {
                if (scanJob === currentCoroutineContext()[Job]) {
                    isScanning.set(false)
                    scanJob = null
                    cardMonitorJob?.cancel()
                }
                try {
                    keyChunkReader?.close()
                } catch (e: IOException) {
                    Log.e("NfcTool", "关闭密钥库失败", e)
                }
                try {
                    mifareClassic.close()
                } catch (e: Exception) {
                    Log.e("NfcTool", "关闭连接失败", e)
                }
            }
        }
    }

    // testKey 返回结果
    sealed class KeyTestResult {
        object Success : KeyTestResult()
        object Failed : KeyTestResult()
        object CardLost : KeyTestResult()
    }

    private fun testKey(mifare: MifareClassic, sector: Int, key: ByteArray, isKeyA: Boolean): KeyTestResult {
        return try {
            // 先检查连接状态
            if (!mifare.isConnected) {
                Log.d("NfcTool", "testKey: Mifare not connected")
                cardLostDetected.set(true)
                return KeyTestResult.CardLost
            }

            val authResult = if (isKeyA) {
                mifare.authenticateSectorWithKeyA(sector, key)
            } else {
                mifare.authenticateSectorWithKeyB(sector, key)
            }

            if (authResult) {
                // 认证成功，尝试读取块来验证密钥确实有效
                try {
                    val blockIndex = mifare.sectorToBlock(sector)
                    mifare.readBlock(blockIndex)
                    KeyTestResult.Success
                } catch (_: TagLostException) {
                    Log.d("NfcTool", "TagLostException during read: card lost")
                    cardLostDetected.set(true)
                    KeyTestResult.CardLost
                } catch (e: IOException) {
                    // 读取失败但认证成功，可能是卡片临时问题，仍然认为密钥正确
                    Log.d("NfcTool", "IOException during read after successful auth: ${e.message}")
                    KeyTestResult.Success
                }
            } else {
                KeyTestResult.Failed
            }
        } catch (_: TagLostException) {
            Log.d("NfcTool", "TagLostException: card lost")
            cardLostDetected.set(true)
            KeyTestResult.CardLost
        } catch (e: IllegalStateException) {
            // "Call connect() first!" - 连接已断开
            Log.d("NfcTool", "IllegalStateException: ${e.message}")
            cardLostDetected.set(true)
            KeyTestResult.CardLost
        } catch (e: IOException) {
            // IOException 通常表示卡片断开或通信失败
            Log.d("NfcTool", "IOException: ${e.message}")
            cardLostDetected.set(true)
            KeyTestResult.CardLost
        } catch (e: Exception) {
            // 其他异常，检查是否与卡片丢失相关
            Log.d("NfcTool", "Unexpected error in testKey: ${e.javaClass.simpleName} - ${e.message}")
            cardLostDetected.set(true)
            KeyTestResult.CardLost
        }
    }

    private fun stopScan() {
        isScanning.set(false)
        isWaitingForCard.set(false)
        cardLostDetected.set(false)
        cardMonitorJob?.cancel()
        scanJob?.cancel(CancellationException("用户停止扫描"))

        // 保存进度
        currentCardUid?.let { uid ->
            saveProgress(uid, foundKeys, testedChunkIndex.get())

            // 保存未完成的卡片记录
            currentCardType?.let { cardType ->
                CardRecordManager.saveCardRecord(
                    applicationContext,
                    uid,
                    cardType,
                    currentSectorCount,
                    foundKeys.toMap()
                )
            }
        }

        scanButtonText = "开始扫描"
        scanButtonEnabled = true
        keyCountText = "密钥库: $totalKeyCount 个密钥"
        scanProgressText = "准备就绪"
        appendLog("扫描已停止，进度已保存")
    }

    private fun updateKeyDisplay() {
        val sb = StringBuilder()
        foundKeys.forEach { (sector, key) ->
            sb.append("扇区 $sector: ")
            sb.append("A=${key.keyA ?: "未找到"} ")
            sb.append("B=${key.keyB ?: "未找到"}\n")
        }
        keyDisplayText = sb.toString()
    }

    private fun appendLog(msg: String) {
        logText += "$msg\n"
    }

    private fun bytesToHex(bytes: ByteArray): String {
        return bytes.joinToString("") { "%02X".format(it) }
    }

    private fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { index ->
        val charIndex = index * 2
        val high = Character.digit(hex[charIndex], 16)
        val low = Character.digit(hex[charIndex + 1], 16)
        require(high >= 0 && low >= 0) { "密钥包含无效十六进制字符" }
        ((high shl 4) or low).toByte()
    }

    private fun getMifareType(type: Int): String {
        return when (type) {
            MifareClassic.TYPE_CLASSIC -> "Mifare Classic"
            MifareClassic.TYPE_PLUS -> "Mifare Plus"
            MifareClassic.TYPE_PRO -> "Mifare Pro"
            else -> "Unknown"
        }
    }
}
