package io.github.hwebuse.shurufa.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.file.Files

class MediaCacheEvictionTest {

    @Test
    fun readBytesLimited_acceptsWithinLimitAndRejectsOversized() {
        val ok = MediaCommitter.readBytesLimited(ByteArrayInputStream(ByteArray(100)), 100L)
        assertNotNull(ok)
        assertEquals(100, ok!!.size)

        val tooBig = MediaCommitter.readBytesLimited(ByteArrayInputStream(ByteArray(101)), 100L)
        assertNull(tooBig)
    }

    @Test
    fun evictCacheIfNeeded_removesOldestFilesFirst() {
        val dir = Files.createTempDirectory("shurufa_cache_test").toFile()
        try {
            val f1 = dir.resolve("old.gif").apply { writeBytes(ByteArray(50)); setLastModified(1000L) }
            val f2 = dir.resolve("mid.gif").apply { writeBytes(ByteArray(50)); setLastModified(2000L) }
            val f3 = dir.resolve("new.gif").apply { writeBytes(ByteArray(50)); setLastModified(3000L) }

            val removed = MediaCommitter.evictCacheIfNeeded(dir, 100L)
            assertEquals(1, removed)
            assertEquals(false, f1.exists())
            assertEquals(true, f2.exists())
            assertEquals(true, f3.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
