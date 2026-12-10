package app.echo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchLexiconTest {

    @Test
    fun bidirectionalClusterExpansionWorks() {
        val fromChem = SearchLexicon.expand("化学")
        assertTrue(fromChem.contains("化学"))
        assertTrue(fromChem.contains("反应"))

        // 反向查询同簇词汇也能双向联想到「化学」
        val fromReaction = SearchLexicon.expand("复分解")
        assertTrue(fromReaction.contains("化学"))
        assertTrue(fromReaction.contains("机理"))
    }

    @Test
    fun caseInsensitiveAndBilingualExpansionWorks() {
        val fromAndroid = SearchLexicon.expand("Android")
        assertTrue(fromAndroid.contains("Android"))
        assertTrue(fromAndroid.contains("安卓"))
        assertTrue(fromAndroid.contains("kotlin"))
        assertTrue(fromAndroid.contains("aot"))
    }

    @Test
    fun compoundTermTriggersSubstringFallback() {
        val fromCompound = SearchLexicon.expand("吸热反应")
        assertTrue(fromCompound.contains("吸热反应"))
        assertTrue(fromCompound.contains("化学") || fromCompound.contains("热力学"))
        assertTrue(fromCompound.size <= 18)
    }

    @Test
    fun unknownSingleCharReturnsOnlyItself() {
        assertEquals(listOf("啊"), SearchLexicon.expand("啊"))
        assertEquals(emptyList<String>(), SearchLexicon.expand("   "))
    }
}
