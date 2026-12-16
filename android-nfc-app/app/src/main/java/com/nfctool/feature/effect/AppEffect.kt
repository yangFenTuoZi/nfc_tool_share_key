package com.nfctool.feature.effect

sealed interface AppEffect {
    data class Message(val text: String) : AppEffect
    data class Share(
        val fileName: String,
        val mimeType: String,
        val subject: String,
        val text: String? = null,
        val bytes: ByteArray? = null
    ) : AppEffect
}
