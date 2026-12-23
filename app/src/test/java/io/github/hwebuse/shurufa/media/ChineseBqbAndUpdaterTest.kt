package io.github.hwebuse.shurufa.media

import io.github.hwebuse.shurufa.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChineseBqbAndUpdaterTest {

    @Test
    fun buildRawUrl_encodesChineseAndEmojiSegmentsSafely() {
        val url = ChineseBqbProvider.buildRawUrl("000Contribution_贡献BQB/晚安 1.gif")
        assertTrue(url.startsWith("https://raw.githubusercontent.com/zhaoolee/ChineseBQB/master/"))
        assertFalse(url.contains(" "))
        assertTrue(url.contains("%20"))
        assertTrue(url.endsWith(".gif"))
    }

    @Test
    fun buildCompactIndexFromGitTree_filtersOnlyImages() {
        val tree = """
            {
              "tree": [
                {"path": "README.md", "type": "blob"},
                {"path": "001Cat", "type": "tree"},
                {"path": "001Cat/晚安.gif", "type": "blob"},
                {"path": "001Cat/开心.PNG", "type": "blob"}
              ]
            }
        """.trimIndent()
        val compact = ChineseBqbProvider.buildCompactIndexFromGitTree(tree)
        assertNotNull(compact)
        assertTrue(compact!!.contains("001Cat/晚安.gif"))
        assertTrue(compact.contains("001Cat/开心.PNG"))
        assertFalse(compact.contains("README.md"))
    }

    @Test
    fun buildCompactIndexFromOfficialSearch_parsesSrcThumbAndMetadata() {
        val sample = """
            [
              {
                "name": "斗图之王00002.gif",
                "label": "斗图之王00002",
                "src": "media/abc.gif",
                "thumb": "thumbs/abc.webp",
                "animated": true,
                "categoryTitle": "斗图之王",
                "folder": "斗图之王BQB"
              }
            ]
        """.trimIndent()
        val compact = ChineseBqbProvider.buildCompactIndexFromOfficialSearch(sample)
        assertNotNull(compact)
        assertTrue(compact!!.contains("https://zhaoolee.com/ChineseBQB/media/abc.gif"))
        assertTrue(compact.contains("https://zhaoolee.com/ChineseBQB/thumbs/abc.webp"))
        assertTrue(compact.contains("斗图之王"))
    }

    @Test
    fun isNewerVersion_comparesSemVerAccurately() {
        assertTrue(AppUpdater.isNewerVersion("v1.0.0", "0.4.0"))
        assertTrue(AppUpdater.isNewerVersion("v0.10.0", "0.9.9"))
        assertFalse(AppUpdater.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppUpdater.isNewerVersion("v0.4.0", "1.0.0"))
        assertEquals(false, AppUpdater.isNewerVersion("v1.0.0-beta", "1.0.0"))
    }
}
