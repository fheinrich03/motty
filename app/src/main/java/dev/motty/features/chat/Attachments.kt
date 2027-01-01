package dev.motty.features.chat

import java.util.Locale

/**
 * A photo or file picked for a prompt. [uri] is the content URI as text (read when the prompt is
 * sent), [name] the file name as the host will store it (after [Attachments.hostName]).
 */
data class Attachment(val uri: String, val name: String, val size: Long, val isImage: Boolean)

/** How far an upload is: file [index] of [count], [sent] of [total] bytes of that file. */
data class UploadProgress(val index: Int, val count: Int, val name: String, val sent: Long, val total: Long) {
    val percent: Int get() = if (total <= 0) 0 else (sent * 100 / total).toInt().coerceIn(0, 100)
}

object Attachments {
    /** What motty-host accepts per file (`motty-host upload --max-bytes`). */
    const val MAX_FILE_BYTES = 50L shl 20

    /** Files per prompt. */
    const val MAX_PER_PROMPT = 10

    /** The extensions Claude Code reads as images when their path is pasted (host: imageExtensions). */
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp")

    private val MIME_EXTENSIONS = mapOf(
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/gif" to "gif",
        "image/webp" to "webp",
    )

    fun isImageName(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXTENSIONS

    /**
     * The name to upload under: without control characters and path separators, and an image
     * without a known extension (pickers sometimes hand over bare ids) gets one from its type.
     */
    fun hostName(displayName: String?, mimeType: String?): String {
        var name = displayName.orEmpty().substringAfterLast('/').substringAfterLast('\\')
            .map { if (it.isISOControl()) '_' else it }.joinToString("").trim()
        if (name.isEmpty()) name = "file"
        val extension = MIME_EXTENSIONS[mimeType?.lowercase(Locale.ROOT)]
        if (extension != null && !isImageName(name)) name += ".$extension"
        return name
    }

    fun create(uri: String, displayName: String?, mimeType: String?, size: Long): Attachment {
        val name = hostName(displayName, mimeType)
        return Attachment(uri, name, size, isImageName(name))
    }

    /** Why [file] cannot be sent, or null. An unknown size ([Attachment.size] < 0) is checked while uploading. */
    fun refusal(file: Attachment): String? =
        if (file.size > MAX_FILE_BYTES) "${file.name} is ${formatSize(file.size)}, more than the ${formatSize(MAX_FILE_BYTES)} limit" else null

    fun formatSize(bytes: Long): String = when {
        bytes >= 10L shl 20 -> "${bytes shr 20} MB"
        bytes >= 1L shl 20 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
        bytes >= 1L shl 10 -> "${bytes shr 10} KB"
        else -> "$bytes B"
    }

    /** "Uploading photo.jpg (2 of 3) · 45%", or "Sending…" before the first byte. */
    fun describe(progress: UploadProgress?): String = when {
        progress == null -> "Sending…"
        progress.count > 1 -> "Uploading ${progress.name} (${progress.index + 1} of ${progress.count}) · ${progress.percent}%"
        else -> "Uploading ${progress.name} · ${progress.percent}%"
    }
}
