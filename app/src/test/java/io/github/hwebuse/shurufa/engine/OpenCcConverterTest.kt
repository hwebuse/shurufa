package io.github.hwebuse.shurufa.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

class OpenCcConverterTest {

    @Test
    fun phraseFirstMatching_avoidsSingleCharMistakes() {
        val phrases = """
            # License: Apache-2.0
            头发	頭髮
            发财	發財
            后面	後面
            皇后	皇后
        """.trimIndent()
        val chars = """
            # License: Apache-2.0
            发	發
            后	後
            面	麵
        """.trimIndent()

        val converter = OpenCcConverter()
        converter.loadFromStreams(
            ByteArrayInputStream(phrases.toByteArray(Charsets.UTF_8)),
            ByteArrayInputStream(chars.toByteArray(Charsets.UTF_8))
        )

        assertEquals("頭髮", converter.toTraditional("头发"))
        assertEquals("發財", converter.toTraditional("发财"))
        assertEquals("皇后", converter.toTraditional("皇后"))
        assertEquals("後面", converter.toTraditional("后面"))
        assertEquals("皇后的頭髮在後面發財", converter.toTraditional("皇后的头发在后面发财"))
    }

    @Test
    fun multiCandidateSpaceSeparatedTargets_pickFirstWithoutSplittingBugs() {
        val phrases = "干净\t乾淨 乾浄\n陕西历史博物馆\t陝西歷史博物館\n"
        val chars = "干\t乾 幹\n"
        val converter = OpenCcConverter()
        converter.loadFromStreams(
            ByteArrayInputStream(phrases.toByteArray(Charsets.UTF_8)),
            ByteArrayInputStream(chars.toByteArray(Charsets.UTF_8))
        )
        assertEquals("乾淨", converter.toTraditional("干净"))
        assertEquals("陝西歷史博物館", converter.toTraditional("陕西历史博物馆"))
    }
}
