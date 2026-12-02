package com.berkayyetgin.kuranayetezberle.cache

import com.berkayyetgin.kuranayetezberle.data.AyahAudioSource
import com.berkayyetgin.kuranayetezberle.data.SurahAudio
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioCachePolicyTest {
    private val audio = SurahAudio(
        surahId = 2,
        recitationId = 13,
        url = "https://example.test/002.mp3",
        durationSeconds = 7054,
        audioSize = 60 * 1024L, // 60 KB, larger than MIN_VALID_SIZE_BYTES (50 KB)
    )

    @Test
    fun validCacheIgnoresBundledAudioSizeThatDoesNotMatchTheCdnFile() {
        withTempDir { dir ->
            // Regression: bundled audio_size for Saad al-Ghamdi is ~2x the size the CDN serves,
            // which made every completed download look partial and fall back to streaming.
            val file = File(dir, "13-2.mp3")
            file.writeBytes(ByteArray(60 * 1024))
            AudioCachePolicy.sizeMetadataFileFor(file).writeText((60 * 1024L).toString())

            assertTrue(AudioCachePolicy.isValidCachedAudio(file))
        }
    }

    @Test
    fun fullSurahCacheMustMatchPersistedServerSizeWhenPresent() {
        withTempDir { dir ->
            val file = File(dir, "13-2.mp3").also { it.writeBytes(ByteArray(60 * 1024)) }
            val metadata = AudioCachePolicy.sizeMetadataFileFor(file)

            metadata.writeText((60 * 1024L).toString())
            assertTrue(AudioCachePolicy.isValidCachedAudio(file))
            metadata.writeText((70 * 1024L).toString())
            assertFalse(AudioCachePolicy.isValidCachedAudio(file))
        }
    }

    @Test
    fun zeroByteAndPartialCacheAreInvalid() {
        withTempDir { dir ->
            val empty = File(dir, "empty.mp3").also { it.writeBytes(ByteArray(0)) }
            val partial = File(dir, "partial.mp3").also { it.writeBytes(ByteArray(40 * 1024)) }

            assertFalse(AudioCachePolicy.isValidCachedAudio(empty))
            assertFalse(AudioCachePolicy.isValidCachedAudio(partial))
        }
    }

    @Test
    fun legacyDownloadWithoutSizeMetadataIsAccepted() {
        withTempDir { dir ->
            val file = File(dir, "13-2.mp3")
            file.writeBytes(ByteArray(60 * 1024))

            assertTrue(AudioCachePolicy.isValidCachedAudio(file))
        }
    }

    @Test
    fun completeDownloadUsesHttpContentLengthWhenKnown() {
        withTempDir { dir ->
            val complete = File(dir, "complete.mp3").also { it.writeBytes(ByteArray(60 * 1024)) }
            val short = File(dir, "short.mp3").also { it.writeBytes(ByteArray(55 * 1024)) }

            assertTrue(AudioCachePolicy.isCompleteDownloadedAudio(complete, expectedBytes = 60 * 1024L))
            assertFalse(AudioCachePolicy.isCompleteDownloadedAudio(short, expectedBytes = 60 * 1024L))
        }
    }

    @Test
    fun cacheFileNamesSeparateFullSurahAndAyahSources() {
        val ayahAudio = AyahAudioSource(
            reciterId = 1003,
            surahId = 2,
            ayahNumber = 5,
            url = "https://example.test/002005.mp3",
        )

        assertTrue(AudioCachePolicy.cacheFileName(audio).contains("13-2.mp3"))
        assertTrue(AudioCachePolicy.cacheFileName(ayahAudio).contains("1003-2-5.mp3"))
        assertFalse(AudioCachePolicy.cacheFileName(audio) == AudioCachePolicy.cacheFileName(ayahAudio))
    }

    @Test
    fun ayahAudioRequiresMatchingPersistedSizeMetadata() {
        withTempDir { dir ->
            val ayah = File(dir, "1003-1-1.mp3").also { it.writeBytes(ByteArray(12 * 1024)) }
            val metadata = AudioCachePolicy.sizeMetadataFileFor(ayah)

            assertFalse(AudioCachePolicy.isValidCachedAyahAudio(ayah))
            metadata.writeText((12 * 1024L).toString())
            assertTrue(AudioCachePolicy.isValidCachedAyahAudio(ayah))
            metadata.writeText((11 * 1024L).toString())
            assertFalse(AudioCachePolicy.isValidCachedAyahAudio(ayah))
            assertFalse(AudioCachePolicy.isValidCachedAudio(ayah))
        }
    }

    @Test
    fun shortAyahUnderEightKilobytesIsAcceptedWhenSizeMatches() {
        withTempDir { dir ->
            // Regression: Maher Al-Muaiqly 64 kbps 89:1 is 6268 bytes (< 8 KB).
            val shortAyah = File(dir, "1004-89-1.mp3").also { it.writeBytes(ByteArray(6268)) }
            AudioCachePolicy.sizeMetadataFileFor(shortAyah).writeText("6268")
            val tiny = File(dir, "1004-89-2.mp3").also { it.writeBytes(ByteArray(512)) }
            AudioCachePolicy.sizeMetadataFileFor(tiny).writeText("512")

            assertTrue(AudioCachePolicy.isCompleteDownloadedAyahAudio(shortAyah, expectedBytes = 6268L))
            assertTrue(AudioCachePolicy.isValidCachedAyahAudio(shortAyah))
            assertFalse(AudioCachePolicy.isCompleteDownloadedAyahAudio(tiny, expectedBytes = 512L))
            assertFalse(AudioCachePolicy.isValidCachedAyahAudio(tiny))
        }
    }

    @Test
    fun completeAyahDownloadUsesHttpContentLengthWhenKnown() {
        withTempDir { dir ->
            val complete = File(dir, "ayah-complete.mp3").also { it.writeBytes(ByteArray(12 * 1024)) }
            val short = File(dir, "ayah-short.mp3").also { it.writeBytes(ByteArray(9 * 1024)) }

            assertTrue(AudioCachePolicy.isCompleteDownloadedAyahAudio(complete, expectedBytes = 12 * 1024L))
            assertFalse(AudioCachePolicy.isCompleteDownloadedAyahAudio(short, expectedBytes = 12 * 1024L))
        }
    }

    @Test
    fun tempFileUsesFinalFileNameWithTmpSuffix() {
        withTempDir { dir ->
            val target = File(dir, "13-2.mp3")

            assertTrue(AudioCachePolicy.tempFileFor(target).name.endsWith(".mp3.tmp"))
        }
    }

    private fun withTempDir(block: (File) -> Unit) {
        val dir = createTempDirectory(prefix = "audio-cache-policy").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }
}
