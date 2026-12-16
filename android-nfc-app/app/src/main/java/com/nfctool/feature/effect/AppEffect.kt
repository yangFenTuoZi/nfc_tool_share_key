package com.nfctool.feature.effect

sealed interface AppEffect {
    data class Message(val text: String) : AppEffect
    data class Share(
        val fileName: String,
        val mimeType: String,
        val subject: String,
        val text: String? = null,
        val bytes: ByteArray? = null
    ) : AppEffect {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as Share

            if (fileName != other.fileName) return false
            if (mimeType != other.mimeType) return false
            if (subject != other.subject) return false
            if (text != other.text) return false
            if (!bytes.contentEquals(other.bytes)) return false

            return true
        }

        override fun hashCode(): Int {
            var result = fileName.hashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + subject.hashCode()
            result = 31 * result + text.hashCode()
            result = 31 * result + (bytes?.contentHashCode() ?: 0)
            return result
        }
    }
}
