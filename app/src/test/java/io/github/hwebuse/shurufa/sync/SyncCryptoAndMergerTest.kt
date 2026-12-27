package io.github.hwebuse.shurufa.sync

import io.github.hwebuse.shurufa.data.ClipboardItem
import io.github.hwebuse.shurufa.data.FavoriteSticker
import io.github.hwebuse.shurufa.data.UserDictHelper
import io.github.hwebuse.shurufa.engine.UserFreqRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCryptoAndMergerTest {

    @Test
    fun syncCrypto_roundTripsAndRejectsWrongPassphrase() {
        val plain = """{"items":[{"word":"五笔","freq":12}]}"""
        val encrypted = SyncCrypto.wrapIfPassphraseSet(plain, "MyStrongPassphrase!2026")
        assertTrue(encrypted.contains("\"encrypted\":true"))
        assertFalse(encrypted.contains("五笔"))

        val decrypted = SyncCrypto.unwrapIfEncrypted(encrypted, "MyStrongPassphrase!2026")
        assertEquals(plain, decrypted)

        var failed = false
        try {
            SyncCrypto.unwrapIfEncrypted(encrypted, "WrongPass")
        } catch (_: Exception) {
            failed = true
        }
        assertTrue("Wrong passphrase must fail GCM auth tag", failed)

        // 无口令时原样返回
        assertEquals(plain, SyncCrypto.wrapIfPassphraseSet(plain, ""))
        assertEquals(plain, SyncCrypto.unwrapIfEncrypted(plain, ""))
    }

    @Test
    fun mergeUserFreq_respectsMaxFreqAndSoftDeleteTombstones() {
        val local = listOf(
            UserFreqRecord("wubi", "ggtt", "五笔", freq = 5, lastUsedTs = 100L, pinned = false, updatedTs = 100L, deleted = false),
            UserFreqRecord("pinyin", "ceshi", "测试", freq = 0, lastUsedTs = 0L, pinned = false, updatedTs = 500L, deleted = true)
        )
        val remote = listOf(
            UserFreqRecord("wubi", "ggtt", "五笔", freq = 9, lastUsedTs = 200L, pinned = true, updatedTs = 200L, deleted = false),
            UserFreqRecord("pinyin", "ceshi", "测试", freq = 3, lastUsedTs = 300L, pinned = false, updatedTs = 300L, deleted = false)
        )
        val merged = SyncMerger.mergeUserFreq(local, remote).associateBy { it.word }
        assertEquals(9, merged["五笔"]!!.freq)
        assertTrue(merged["五笔"]!!.pinned)
        assertFalse(merged["五笔"]!!.deleted)
        // 本地删除时间 500 > 远端 300，防回弹
        assertTrue(merged["测试"]!!.deleted)
    }

    @Test
    fun mergePinnedClips_neverIncludesUnpinnedItems() {
        val local = listOf(
            ClipboardItem(1L, "keep-me", 100L, pinned = true),
            ClipboardItem(2L, "secret-normal", 200L, pinned = false)
        )
        val remote = listOf(
            ClipboardItem(3L, "remote-pin", 300L, pinned = true),
            ClipboardItem(4L, "remote-normal", 400L, pinned = false)
        )
        val merged = SyncMerger.mergePinnedClips(local, remote)
        assertEquals(listOf("remote-pin", "keep-me"), merged.map { it.content })
    }

    @Test
    fun mergeCustomPhrasesAndStickers_preferLatestTimestamp() {
        val phrases = SyncMerger.mergeCustomPhrases(
            listOf(UserDictHelper.CustomPhraseRecord("addr", "old", 100L, false)),
            listOf(UserDictHelper.CustomPhraseRecord("addr", "new", 200L, false))
        )
        assertEquals("new", phrases.single().content)

        val stickers = SyncMerger.mergeFavoriteStickers(
            listOf(FavoriteSticker("https://a.example/1.gif", "old", "chinesebqb", 100L, false)),
            listOf(FavoriteSticker("https://a.example/1.gif", "old", "chinesebqb", 250L, true))
        )
        assertTrue(stickers.single().deleted)
    }

    @Test
    fun mergeNextWords_respectsMaxFreqAndSoftDeleteTombstones() {
        val local = listOf(
            UserDictHelper.NextWordRecord("你", "好", freq = 3, lastUsedTs = 100L, updatedTs = 100L, deleted = false),
            UserDictHelper.NextWordRecord("你", "错", freq = 0, lastUsedTs = 0L, updatedTs = 500L, deleted = true)
        )
        val remote = listOf(
            UserDictHelper.NextWordRecord("你", "好", freq = 7, lastUsedTs = 300L, updatedTs = 300L, deleted = false),
            UserDictHelper.NextWordRecord("你", "错", freq = 2, lastUsedTs = 200L, updatedTs = 200L, deleted = false)
        )
        val merged = SyncMerger.mergeNextWords(local, remote).associateBy { "${it.prevWord}->${it.nextWord}" }
        assertEquals(7, merged["你->好"]!!.freq)
        assertFalse(merged["你->好"]!!.deleted)
        assertTrue(merged["你->错"]!!.deleted)
    }

    @Test
    fun normalizeRepo_acceptsSlugAndFullUrlAndRejectsInvalid() {
        assertEquals("alice/shurufa_data", GitHubSyncManager.normalizeRepo("alice/shurufa_data"))
        assertEquals("alice/my-sync", GitHubSyncManager.normalizeRepo("https://github.com/alice/my-sync.git/"))
        assertEquals("hwebuse/shurufa_data", GitHubSyncManager.normalizeRepo("github.com/hwebuse/shurufa_data"))
        assertEquals(null, GitHubSyncManager.normalizeRepo(""))
        assertEquals(null, GitHubSyncManager.normalizeRepo("onlyname"))
        assertEquals(null, GitHubSyncManager.normalizeRepo("alice/repo/extra"))
    }
}
