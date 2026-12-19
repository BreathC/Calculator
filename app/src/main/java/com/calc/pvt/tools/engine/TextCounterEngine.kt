package com.calc.pvt.tools.engine

import com.calc.pvt.core.AppExecutors
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern
import kotlin.math.ceil

/**
 * High-performance pure-Kotlin Unicode text analytics engine.
 *
 * Uses [BreakIterator.getCharacterInstance] for accurate grapheme-cluster counting
 * (ZWJ emojis, flags, skin-tone modifiers, Bengali/Hindi combining marks) and
 * pre-compiled non-backtracking static [Regex]/[Pattern] matchers for words,
 * sentences, URLs, emails, and numbers.
 */
object TextCounterEngine {

    private const val WORDS_PER_MIN_READING = 200.0
    private const val WORDS_PER_MIN_SPEAKING = 130.0
    private const val DEFAULT_DEBOUNCE_MS = 120L

    // Pre-compiled static Regex / Pattern instances (zero allocations per keystroke)
    private val WORD_REGEX = Regex("[\\p{L}\\p{M}\\p{N}]+(?:['’][\\p{L}\\p{M}\\p{N}]+)*")
    private val SENTENCE_REGEX = Regex(
        "[^\\s.!?।\\r\\n](?:[^.!?।\\r\\n]|[.!?।](?![\\s\"'”’)\\]]|$))*"
    )
    private val URL_REGEX = Regex("(?:https?://|www\\.)[^\\s<>\"'()\\[\\]{}]+", RegexOption.IGNORE_CASE)
    private val EMAIL_REGEX = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val NUMBER_REGEX = Regex("(?<![\\p{L}\\p{M}])[-+]?\\d+(?:[.,]\\d+)*(?![\\p{L}\\p{M}])")

    private val WORD_PATTERN: Pattern = WORD_REGEX.toPattern()
    private val SENTENCE_PATTERN: Pattern = SENTENCE_REGEX.toPattern()
    private val URL_PATTERN: Pattern = URL_REGEX.toPattern()
    private val EMAIL_PATTERN: Pattern = EMAIL_REGEX.toPattern()
    private val NUMBER_PATTERN: Pattern = NUMBER_REGEX.toPattern()

    data class TextStats(
        val charsWithSpaces: Int,
        val charsWithoutSpaces: Int,
        val words: Int,
        val sentences: Int,
        val paragraphs: Int,
        val lines: Int,
        val urls: Int,
        val emails: Int,
        val numbers: Int,
        val utf8Bytes: Int,
        val readingTimeSeconds: Int,
        val speakingTimeSeconds: Int
    ) {
        companion object {
            val EMPTY = TextStats(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        }
    }

    /**
     * Synchronous analysis entry point suitable for unit tests and background execution.
     */
    fun analyze(text: String): TextStats {
        return analyzeCancellable(text, isCancelled = null) ?: TextStats.EMPTY
    }

    /**
     * Cancellable analysis pass returning null cleanly if [isCancelled] becomes true mid-run.
     */
    fun analyzeCancellable(text: String, isCancelled: (() -> Boolean)?): TextStats? {
        if (text.isEmpty()) return TextStats.EMPTY

        // 1. Grapheme cluster counts (characters with & without spaces)
        var charsWithSpaces = 0
        var charsWithoutSpaces = 0
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            charsWithSpaces++
            var allSpace = true
            var i = start
            while (i < end) {
                val cp = Character.codePointAt(text, i)
                if (!isWhitespaceCodePoint(cp)) {
                    allSpace = false
                    break
                }
                i += Character.charCount(cp)
            }
            if (!allSpace) {
                charsWithoutSpaces++
            }
            if ((charsWithSpaces and 4095) == 0 && isCancelled?.invoke() == true) {
                return null
            }
            start = end
            end = iterator.next()
        }

        // 2. Pattern-based counts (O(N) without MatchResult heap churn)
        val words = countPatternMatches(WORD_PATTERN, text, isCancelled) ?: return null
        val sentences = countPatternMatches(SENTENCE_PATTERN, text, isCancelled) ?: return null
        val urlsResult = collectRangesAndCount(URL_PATTERN, text, isCancelled) ?: return null
        val emailsResult = collectRangesAndCount(EMAIL_PATTERN, text, isCancelled) ?: return null
        val numbers = countNumbersExcludingSpans(
            text = text,
            excludedSpans = urlsResult.spans + emailsResult.spans,
            isCancelled = isCancelled
        ) ?: return null
        val urls = urlsResult.count
        val emails = emailsResult.count

        // 3. Lines, paragraphs & UTF-8 byte count in a single O(N) pass
        val structural = countStructureAndUtf8Bytes(text, isCancelled) ?: return null

        val readSecs = if (words > 0) ceil((words * 60.0) / WORDS_PER_MIN_READING).toInt() else 0
        val speakSecs = if (words > 0) ceil((words * 60.0) / WORDS_PER_MIN_SPEAKING).toInt() else 0

        return TextStats(
            charsWithSpaces = charsWithSpaces,
            charsWithoutSpaces = charsWithoutSpaces,
            words = words,
            sentences = sentences,
            paragraphs = structural.paragraphs,
            lines = structural.lines,
            urls = urls,
            emails = emails,
            numbers = numbers,
            utf8Bytes = structural.utf8Bytes,
            readingTimeSeconds = readSecs,
            speakingTimeSeconds = speakSecs
        )
    }

    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return "0s"
        if (seconds < 60) return "${seconds}s"
        val hours = seconds / 3600
        val mins = (seconds % 3600) / 60
        val remSecs = seconds % 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> "${hours}h"
            remSecs > 0 -> "${mins}m ${remSecs}s"
            else -> "${mins}m"
        }
    }

    private data class SpanCount(
        val count: Int,
        val spans: List<Long>
    )

    private fun collectRangesAndCount(
        pattern: Pattern,
        text: String,
        isCancelled: (() -> Boolean)?
    ): SpanCount? {
        var count = 0
        var spans: ArrayList<Long>? = null
        val matcher = pattern.matcher(text)
        while (matcher.find()) {
            count++
            val list = spans ?: ArrayList<Long>(4).also { spans = it }
            // Pack start (high 32 bits) and end (low 32 bits) into a single Long to avoid Pair/IntRange boxing
            list.add((matcher.start().toLong() shl 32) or (matcher.end().toLong() and 0xFFFF_FFFFL))
            if ((count and 2047) == 0 && isCancelled?.invoke() == true) {
                return null
            }
        }
        return SpanCount(count, spans ?: emptyList())
    }

    private fun countNumbersExcludingSpans(
        text: String,
        excludedSpans: List<Long>,
        isCancelled: (() -> Boolean)?
    ): Int? {
        if (excludedSpans.isEmpty()) {
            return countPatternMatches(NUMBER_PATTERN, text, isCancelled)
        }
        var count = 0
        var iter = 0
        val matcher = NUMBER_PATTERN.matcher(text)
        while (matcher.find()) {
            iter++
            val s = matcher.start()
            val e = matcher.end()
            var insideLink = false
            for (k in excludedSpans.indices) {
                val packed = excludedSpans[k]
                val exStart = (packed ushr 32).toInt()
                val exEnd = packed.toInt()
                if (s < exEnd && e > exStart) {
                    insideLink = true
                    break
                }
            }
            if (!insideLink) {
                count++
            }
            if ((iter and 2047) == 0 && isCancelled?.invoke() == true) {
                return null
            }
        }
        return count
    }

    private fun countPatternMatches(
        pattern: Pattern,
        text: String,
        isCancelled: (() -> Boolean)?
    ): Int? {
        var count = 0
        val matcher = pattern.matcher(text)
        while (matcher.find()) {
            count++
            if ((count and 2047) == 0 && isCancelled?.invoke() == true) {
                return null
            }
        }
        return count
    }

    private data class StructuralCounts(
        val lines: Int,
        val paragraphs: Int,
        val utf8Bytes: Int
    )

    private fun countStructureAndUtf8Bytes(
        text: String,
        isCancelled: (() -> Boolean)?
    ): StructuralCounts? {
        val len = text.length
        var lines = 1
        var paragraphs = 0
        var inParagraph = false
        var lineHasNonSpace = false
        var utf8Bytes = 0
        var i = 0

        while (i < len) {
            if ((i and 4095) == 0 && isCancelled?.invoke() == true) {
                return null
            }
            val ch = text[i]
            val cp: Int
            if (Character.isHighSurrogate(ch) && i + 1 < len && Character.isLowSurrogate(text[i + 1])) {
                cp = Character.toCodePoint(ch, text[i + 1])
                utf8Bytes += 4
                i += 2
            } else {
                cp = ch.code
                utf8Bytes += when {
                    cp <= 0x7F -> 1
                    cp <= 0x7FF -> 2
                    else -> 3
                }
                i++
            }

            if (cp == '\n'.code) {
                lines++
                if (!lineHasNonSpace) {
                    inParagraph = false
                }
                lineHasNonSpace = false
            } else if (!isWhitespaceCodePoint(cp)) {
                lineHasNonSpace = true
                if (!inParagraph) {
                    paragraphs++
                    inParagraph = true
                }
            }
        }

        return StructuralCounts(
            lines = lines,
            paragraphs = paragraphs,
            utf8Bytes = utf8Bytes
        )
    }

    private fun isWhitespaceCodePoint(cp: Int): Boolean {
        return Character.isWhitespace(cp) || Character.isSpaceChar(cp)
    }

    /**
     * Manages 120ms debouncing + generation-counter cancellation on [AppExecutors.computeExecutor]
     * so typing or pasting 500,000+ characters never causes UI jank or stale overwrites.
     */
    class DebouncedAnalyzer(
        private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
        private val onResult: (TextStats) -> Unit
    ) {
        private val generation = AtomicLong(0L)
        private var pendingRunnable: Runnable? = null

        fun submit(text: String, immediateIfEmptyOrTiny: Boolean = true) {
            pendingRunnable?.let { AppExecutors.removeMainCallbacks(it) }
            val myGen = generation.incrementAndGet()

            if (text.isEmpty()) {
                pendingRunnable = null
                onResult(TextStats.EMPTY)
                return
            }

            if (immediateIfEmptyOrTiny && text.length <= 256) {
                pendingRunnable = null
                AppExecutors.runCompute {
                    val res = analyzeCancellable(text) { generation.get() != myGen } ?: return@runCompute
                    AppExecutors.postMain {
                        if (generation.get() == myGen) {
                            onResult(res)
                        }
                    }
                }
                return
            }

            val task = Runnable {
                AppExecutors.runCompute {
                    val res = analyzeCancellable(text) { generation.get() != myGen } ?: return@runCompute
                    AppExecutors.postMain {
                        if (generation.get() == myGen) {
                            onResult(res)
                        }
                    }
                }
            }
            pendingRunnable = task
            AppExecutors.postMainDelayed(debounceMs, task)
        }

        fun cancelAll() {
            generation.incrementAndGet()
            pendingRunnable?.let { AppExecutors.removeMainCallbacks(it) }
            pendingRunnable = null
        }
    }
}
