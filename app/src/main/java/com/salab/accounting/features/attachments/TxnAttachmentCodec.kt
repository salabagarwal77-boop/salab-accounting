package com.salab.accounting.features.attachments

import java.util.Locale

/**
 * Pure-JVM codec & validator for offline transaction photo attachments (Bilty / LR / Purchase Bill).
 * Zero Room schema migration: stored as compact [ATT:file1.jpg,file2.jpg] tag inside TxnEntity.note.
 */
object TxnAttachmentCodec {

    const val TAG_KEY = "ATT"
    const val MAX_ATTACHMENTS = 5
    private const val MAX_FILE_NAME_LEN = 80

    private val SAFE_NAME_REGEX = Regex("^[A-Za-z0-9._-]+\\.(jpg|jpeg|png)$", RegexOption.IGNORE_CASE)
    private val ATT_TAG_REGEX = Regex("\\[$TAG_KEY:([^\\]]*)]")

    fun isValidAttachmentFileName(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty() || clean.length > MAX_FILE_NAME_LEN) return false
        if (clean.contains("..") || clean.contains('/') || clean.contains('\\')) return false
        if (clean.startsWith(".")) return false
        return SAFE_NAME_REGEX.matches(clean)
    }

    fun buildNewFileName(
        prefix: String = "att",
        timestampMs: Long,
        seq: Int = 0
    ): String {
        val safePrefix = prefix.trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .take(16)
            .ifBlank { "att" }
        val safeSeq = seq.coerceIn(0, 999)
        return "${safePrefix}_${timestampMs}_${safeSeq}.jpg"
    }

    fun parseAttachmentNames(note: String): List<String> {
        if (note.isBlank()) return emptyList()
        val raw = ATT_TAG_REGEX.find(note)?.groupValues?.get(1)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        raw.split(",").forEach { part ->
            val name = part.trim()
            if (isValidAttachmentFileName(name)) {
                out.add(name)
                if (out.size >= MAX_ATTACHMENTS) return out.toList()
            }
        }
        return out.toList()
    }

    fun stripAttachmentTag(note: String): String =
        note.replace(ATT_TAG_REGEX, "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()

    fun encodeAttachmentTag(baseNote: String, fileNames: List<String>): String {
        val cleanedBase = stripAttachmentTag(baseNote)
        val valid = LinkedHashSet<String>()
        fileNames.forEach { raw ->
            val name = raw.trim()
            if (isValidAttachmentFileName(name) && valid.size < MAX_ATTACHMENTS) {
                valid.add(name)
            }
        }
        if (valid.isEmpty()) return cleanedBase
        val tag = "[$TAG_KEY:${valid.joinToString(",")}]"
        return if (cleanedBase.isBlank()) tag else "$cleanedBase $tag"
    }

    fun addAttachmentName(existing: List<String>, newName: String): List<String> {
        val clean = newName.trim()
        if (!isValidAttachmentFileName(clean)) return existing.take(MAX_ATTACHMENTS)
        val out = LinkedHashSet<String>()
        existing.forEach { name ->
            if (isValidAttachmentFileName(name) && out.size < MAX_ATTACHMENTS) out.add(name)
        }
        if (out.size < MAX_ATTACHMENTS) {
            out.add(clean)
        }
        return out.toList()
    }

    fun removeAttachmentName(existing: List<String>, target: String): List<String> =
        existing.filterNot { it == target.trim() }

    fun formatStorageSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> {
                val kb = (safe + 512L) / 1024L
                "$kb KB"
            }
            else -> {
                val mb = safe.toDouble() / (1024.0 * 1024.0)
                "%.1f MB".format(Locale.US, mb)
            }
        }
    }
}
