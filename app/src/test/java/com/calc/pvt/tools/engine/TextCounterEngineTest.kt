package com.calc.pvt.tools.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextCounterEngineTest {

    @Test
    fun analyze_emptyStringReturnsAllZeros() {
        val stats = TextCounterEngine.analyze("")
        assertEquals(TextCounterEngine.TextStats.EMPTY, stats)
        assertEquals("0s", TextCounterEngine.formatDuration(stats.readingTimeSeconds))
    }

    @Test
    fun analyze_whitespaceOnlyHasZeroWordsAndZeroNonSpaceChars() {
        val input = "   \n\t  \n "
        val stats = TextCounterEngine.analyze(input)
        assertEquals(9, stats.charsWithSpaces)
        assertEquals(0, stats.charsWithoutSpaces)
        assertEquals(0, stats.words)
        assertEquals(0, stats.sentences)
        assertEquals(0, stats.paragraphs)
        assertEquals(3, stats.lines)
        assertEquals(input.toByteArray(Charsets.UTF_8).size, stats.utf8Bytes)
    }

    @Test
    fun analyze_zwjEmojisFlagsAndSkinToneModifiersCountAsGraphemes() {
        // Family ZWJ emoji (length=11 UTF-16 code units, 1 grapheme),
        // India flag (4 code units, 1 grapheme),
        // Thumbs up medium skin tone (4 code units, 1 grapheme).
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"
        val flag = "\uD83C\uDDEE\uD83C\uDDF3"
        val thumbsSkin = "\uD83D\uDC4D\uD83C\uDFFD"
        val input = "$family $flag $thumbsSkin"

        assertTrue(input.length >= 21)
        val stats = TextCounterEngine.analyze(input)
        assertEquals(5, stats.charsWithSpaces) // 3 emoji graphemes + 2 spaces
        assertEquals(3, stats.charsWithoutSpaces)
        assertEquals(input.toByteArray(Charsets.UTF_8).size, stats.utf8Bytes)
    }

    @Test
    fun analyze_bengaliAndHindiScriptsWithCombiningMarksAndDanda() {
        val bengali = "আমি বাংলায় গান গাই। তুমি কেমন আছো?"
        val bengaliStats = TextCounterEngine.analyze(bengali)
        assertEquals(7, bengaliStats.words)
        assertEquals(2, bengaliStats.sentences)
        assertEquals(1, bengaliStats.paragraphs)
        assertEquals(1, bengaliStats.lines)
        assertEquals(bengali.toByteArray(Charsets.UTF_8).size, bengaliStats.utf8Bytes)
        // Grapheme clusters should be strictly fewer than raw UTF-16 chars due to matras/combining marks
        assertTrue(bengaliStats.charsWithoutSpaces < bengali.replace(" ", "").length)

        val hindi = "नमस्ते दुनिया। आज 25 जनवरी 2025 है!"
        val hindiStats = TextCounterEngine.analyze(hindi)
        assertEquals(7, hindiStats.words)
        assertEquals(2, hindiStats.sentences)
        assertEquals(2, hindiStats.numbers) // 25, 2025
        assertEquals(hindi.toByteArray(Charsets.UTF_8).size, hindiStats.utf8Bytes)
        assertTrue(hindiStats.charsWithoutSpaces < hindi.replace(" ", "").length)
    }

    @Test
    fun analyze_urlsEmailsNumbersParagraphsAndTimes() {
        val input = "Visit https://example.com/path?x=1 or www.calc.in now.\n\nContact dev@calc.org for 42 items costing 3.14 USD!"
        val stats = TextCounterEngine.analyze(input)

        assertEquals(2, stats.urls)
        assertEquals(1, stats.emails)
        assertEquals(2, stats.numbers) // 42, 3.14
        assertEquals(2, stats.sentences)
        assertEquals(2, stats.paragraphs)
        assertEquals(3, stats.lines)
        assertTrue(stats.readingTimeSeconds > 0)
        assertTrue(stats.speakingTimeSeconds >= stats.readingTimeSeconds)
        assertEquals(input.toByteArray(Charsets.UTF_8).size, stats.utf8Bytes)
    }

    @Test
    fun analyze_500kCharactersStressTestAndCancellation() {
        // Exact 20-char line repeated 25,000 times = 500,000 characters
        val unit = "alpha beta 1234 item" // 20 chars: 4 words, 1 number, 17 non-space
        val unitWithNewline = "alpha beta 1234 it!\n" // 20 chars: 4 words, 1 number, 1 sentence, 16 non-space
        val repetitions = 25_000
        val sb = StringBuilder(repetitions * unitWithNewline.length)
        repeat(repetitions) {
            sb.append(unitWithNewline)
        }
        val hugeInput = sb.toString()
        assertEquals(500_000, hugeInput.length)
        assertEquals(20, unit.length)

        val startMs = System.currentTimeMillis()
        val stats = TextCounterEngine.analyze(hugeInput)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals(500_000, stats.charsWithSpaces)
        assertEquals(25_000 * 16, stats.charsWithoutSpaces)
        assertEquals(25_000 * 4, stats.words)
        assertEquals(25_000, stats.sentences)
        assertEquals(25_000, stats.numbers)
        assertEquals(25_001, stats.lines)
        assertEquals(1, stats.paragraphs)
        assertEquals(500_000, stats.utf8Bytes)
        // 100,000 words -> reading time = 500 min = 30,000s, speaking time = ceil(100000*60/130) = 46154s
        assertEquals(30_000, stats.readingTimeSeconds)
        assertTrue("500K stress took too long: ${elapsedMs}ms", elapsedMs < 3000L)

        // Verify generation/cancellation aborts immediately and returns null
        val cancelled = TextCounterEngine.analyzeCancellable(hugeInput) { true }
        assertNull(cancelled)
    }
}
