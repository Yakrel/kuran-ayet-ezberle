package com.berkayyetgin.kuranayetezberle.cache

import com.berkayyetgin.kuranayetezberle.data.AyahAudioSource
import com.berkayyetgin.kuranayetezberle.data.SurahAudio
import java.io.File

object AudioCachePolicy {
    /**
     * Minimum byte threshold to consider a cached file valid.
     * Prevents accepting empty, zero-byte, or severely truncated downloads as legitimate cache hits.
     */
    private const val MIN_VALID_SIZE_BYTES = 50 * 1024L // 50 KB
    // Short 64 kbps ayahs (e.g. Maher Al-Muaiqly 89:1 = 6.1 KB, 103:1 = 6.5 KB) can be under 8 KB;
    // completeness is enforced by exact Content-Length / .size verification.
    private const val MIN_VALID_AYAH_SIZE_BYTES = 1024L // 1 KB

    fun tempFileFor(target: File): File = File(target.parentFile, "${target.name}.tmp")

    fun sizeMetadataFileFor(target: File): File = File(target.parentFile, "${target.name}.size")

    fun cacheFileName(audio: SurahAudio): String =
        "${audio.recitationId}-${audio.surahId}.mp3"

    fun cacheFileName(audio: AyahAudioSource): String =
        "${audio.reciterId}-${audio.surahId}-${audio.ayahNumber}.mp3"

    /**
     * A full-surah file only reaches its final name after the download was verified against the
     * server's Content-Length/Content-Range and atomically renamed from its `.tmp` file, so the
     * server-verified size persisted next to it is the source of truth.
     *
     * The bundled `audio_size` metadata is deliberately NOT used here: it does not match the files
     * the CDN actually serves (e.g. every Saad al-Ghamdi surah is ~2x smaller on the CDN), which
     * made every completed download look "partial" and fall back to streaming.
     */
    fun isValidCachedAudio(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val length = file.length()
        if (length < MIN_VALID_SIZE_BYTES) return false
        val expectedSize = readSizeMetadata(file)
        // Files downloaded before size metadata existed were still renamed only after verification.
        return expectedSize == null || length == expectedSize
    }

    private fun readSizeMetadata(file: File): Long? = sizeMetadataFileFor(file)
        .takeIf { it.isFile }
        ?.readText()
        ?.trim()
        ?.toLongOrNull()

    fun isValidCachedAyahAudio(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < MIN_VALID_AYAH_SIZE_BYTES) return false
        val expectedSize = readSizeMetadata(file) ?: return false
        return expectedSize >= MIN_VALID_AYAH_SIZE_BYTES && file.length() == expectedSize
    }

    fun isCompleteDownloadedAudio(file: File, expectedBytes: Long?): Boolean {
        if (!file.exists() || !file.isFile) return false
        val length = file.length()
        if (length < MIN_VALID_SIZE_BYTES) return false
        return expectedBytes == null || length == expectedBytes
    }

    fun isCompleteDownloadedAyahAudio(file: File, expectedBytes: Long?): Boolean {
        if (!file.exists() || !file.isFile) return false
        val length = file.length()
        if (length < MIN_VALID_AYAH_SIZE_BYTES) return false
        return expectedBytes == null || length == expectedBytes
    }
}
