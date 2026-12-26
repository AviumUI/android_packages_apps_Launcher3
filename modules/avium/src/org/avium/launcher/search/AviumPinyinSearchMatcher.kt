/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.avium.launcher.search

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import com.github.promeg.pinyinhelper.Pinyin
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Fast, cached Chinese Pinyin (full pinyin, initials, partial syllable, mixed Chinese+pinyin) and
 * Latin/CamelCase search matcher with exact original-title character highlight ranges.
 */
object AviumPinyinSearchMatcher {

    /**
     * Result of matching a query against an app title.
     *
     * @param score Higher scores rank earlier in search results.
     * @param highlightRanges Flattened half-open `[start0, end0, start1, end1, ...]` character
     *   indices into the original app title.
     */
    class MatchResult(
        @JvmField val score: Int,
        @JvmField val highlightRanges: IntArray,
    )

    private class PinyinIndex(
        val title: String,
        val lowerTitle: String,
        val syllables: Array<Array<String>>,
        val rawChars: CharArray,
        val origIndices: IntArray,
        val isChineseToken: BooleanArray,
        val hasChinese: Boolean,
        val latinAcronymIndices: IntArray,
        val latinAcronymLower: String,
    )

    private const val MAX_CACHE_ENTRIES = 1024

    private const val SCORE_DIRECT_PREFIX = 1000
    private const val SCORE_DIRECT_WORD_BOUNDARY = 840
    private const val SCORE_DIRECT_SUBSTRING = 760
    private const val SCORE_PINYIN_PREFIX_FULL = 700
    private const val SCORE_PINYIN_PREFIX_INITIALS = 660
    private const val SCORE_PINYIN_MID_FULL = 540
    private const val SCORE_PINYIN_MID_INITIALS = 480
    private const val SCORE_LATIN_ACRONYM = 500
    private const val BONUS_WHOLE_TITLE = 25

    /** Common multi-pronunciation characters frequently seen in Chinese app names. */
    private val COMMON_POLYPHONES: Map<Char, Array<String>> =
        mapOf(
            '乐' to arrayOf("yue", "le"),
            '重' to arrayOf("chong", "zhong"),
            '长' to arrayOf("chang", "zhang"),
            '行' to arrayOf("xing", "hang"),
            '调' to arrayOf("tiao", "diao"),
            '藏' to arrayOf("cang", "zang"),
            '便' to arrayOf("bian", "pian"),
            '校' to arrayOf("xiao", "jiao"),
            '传' to arrayOf("chuan", "zhuan"),
            '度' to arrayOf("du", "duo"),
            '和' to arrayOf("he", "huo"),
            '还' to arrayOf("hai", "huan"),
            '弹' to arrayOf("tan", "dan"),
            '省' to arrayOf("sheng", "xing"),
            '数' to arrayOf("shu"),
        )

    private val indexCache = ConcurrentHashMap<String, PinyinIndex>()

    @JvmStatic
    fun match(rawQuery: String?, rawTitle: CharSequence?): MatchResult? {
        if (rawQuery.isNullOrBlank() || rawTitle.isNullOrEmpty()) return null
        val title = rawTitle.toString()
        val query = rawQuery.trim().lowercase(Locale.ROOT)
        if (query.isEmpty()) return null

        val index = getOrBuildIndex(title)
        var best: MatchResult? = null

        fun consider(candidate: MatchResult?) {
            if (candidate != null && (best == null || candidate.score > best!!.score)) {
                best = candidate
            }
        }

        // 1. Direct original title match (Chinese or Latin prefix / word boundary / substring)
        val directIdx = index.lowerTitle.indexOf(query)
        if (directIdx >= 0) {
            val score =
                when {
                    directIdx == 0 -> SCORE_DIRECT_PREFIX
                    isWordBoundary(title, directIdx) -> SCORE_DIRECT_WORD_BOUNDARY
                    else -> SCORE_DIRECT_SUBSTRING
                } + if (query.length == title.length) BONUS_WHOLE_TITLE else 0
            consider(MatchResult(score, intArrayOf(directIdx, directIdx + query.length)))
        }

        // Strip spaces for pinyin & acronym matching
        val compactQ = buildString(query.length) {
            for (ch in query) {
                if (!ch.isWhitespace()) append(ch)
            }
        }
        if (compactQ.isEmpty()) return best

        // 2. Syllable-aligned Chinese Pinyin (full pinyin, initials, partial syllable, mixed CN+PY)
        if (index.hasChinese && index.syllables.isNotEmpty()) {
            consider(matchPinyinTokens(index, compactQ))
        }

        // 3. Latin multi-word / CamelCase acronym match (e.g. "cs" -> "CatShare", "ps" -> "Play Store")
        if (compactQ.length >= 2 && index.latinAcronymLower.length >= compactQ.length) {
            val acroIdx = index.latinAcronymLower.indexOf(compactQ)
            if (acroIdx >= 0) {
                val matchedOrig = IntArray(compactQ.length) { k ->
                    index.latinAcronymIndices[acroIdx + k]
                }
                val bonus = if (acroIdx == 0) 20 else 0
                consider(MatchResult(SCORE_LATIN_ACRONYM + bonus, mergeIndicesToRanges(matchedOrig)))
            }
        }

        return best
    }

    /**
     * Returns a [SpannableString] highlighting matched character spans with [highlightColor] and
     * bold emphasis, or null if inputs are empty.
     */
    @JvmStatic
    fun buildHighlightedLabel(
        title: CharSequence?,
        ranges: IntArray?,
        highlightColor: Int,
    ): CharSequence? {
        if (title.isNullOrEmpty() || ranges == null || ranges.size < 2) return null
        val spannable = SpannableString(title)
        val len = title.length
        var i = 0
        while (i + 1 < ranges.size) {
            val start = ranges[i].coerceIn(0, len)
            val end = ranges[i + 1].coerceIn(start, len)
            if (end > start) {
                spannable.setSpan(
                    ForegroundColorSpan(highlightColor),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                spannable.setSpan(
                    StyleSpan(Typeface.BOLD),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            i += 2
        }
        return spannable
    }

    private fun matchPinyinTokens(index: PinyinIndex, query: String): MatchResult? {
        val tokenCount = index.syllables.size
        // Single-character Latin queries only match from the first token to avoid noisy hits.
        val maxStart = if (query.length == 1) 1 else tokenCount
        var bestResult: MatchResult? = null

        for (startToken in 0 until maxStart) {
            val match = matchFromToken(index, query, startToken) ?: continue
            if (bestResult == null || match.score > bestResult.score) {
                bestResult = match
            }
        }
        return bestResult
    }

    private fun matchFromToken(
        index: PinyinIndex,
        query: String,
        startToken: Int,
    ): MatchResult? {
        val tokenCount = index.syllables.size
        val qLen = query.length
        val failed = BooleanArray((tokenCount + 1) * (qLen + 1))
        val matchedTokens = IntArray(tokenCount)
        var usedMultiCharSyllable = false

        fun dfs(tIdx: Int, qPos: Int, depth: Int, hadFullSyllable: Boolean): Int {
            if (qPos == qLen) {
                usedMultiCharSyllable = hadFullSyllable
                return depth
            }
            if (tIdx >= tokenCount) return -1
            val stateKey = tIdx * (qLen + 1) + qPos
            if (failed[stateKey]) return -1

            val remaining = qLen - qPos
            val rawChar = index.rawChars[tIdx]
            val alts = index.syllables[tIdx]

            // Branch A: Exact original character match (handles mixed Chinese + Pinyin like "wx输入")
            if (query[qPos] == rawChar) {
                matchedTokens[depth] = index.origIndices[tIdx]
                val res =
                    dfs(tIdx + 1, qPos + 1, depth + 1, hadFullSyllable || index.isChineseToken[tIdx])
                if (res > 0) return res
            }

            if (index.isChineseToken[tIdx]) {
                // Branch B: Full syllable consumption (prefer full syllable match first)
                for (syl in alts) {
                    if (remaining >= syl.length && query.regionMatches(qPos, syl, 0, syl.length)) {
                        matchedTokens[depth] = index.origIndices[tIdx]
                        val res = dfs(tIdx + 1, qPos + syl.length, depth + 1, true)
                        if (res > 0) return res
                    }
                }

                // Branch C: Partial prefix of the final syllable (consumes all remaining query chars)
                for (syl in alts) {
                    if (remaining in 2 until syl.length && syl.regionMatches(0, query, qPos, remaining)) {
                        matchedTokens[depth] = index.origIndices[tIdx]
                        usedMultiCharSyllable = true
                        return depth + 1
                    }
                }

                // Branch D: Single initial letter match (e.g., "wx" -> "wei xin")
                for (syl in alts) {
                    if (syl.isNotEmpty() && query[qPos] == syl[0]) {
                        matchedTokens[depth] = index.origIndices[tIdx]
                        val res = dfs(tIdx + 1, qPos + 1, depth + 1, hadFullSyllable)
                        if (res > 0) return res
                        break
                    }
                }
            }

            failed[stateKey] = true
            return -1
        }

        val count = dfs(startToken, 0, 0, false)
        if (count <= 0) return null

        val baseScore =
            if (startToken == 0) {
                if (usedMultiCharSyllable) SCORE_PINYIN_PREFIX_FULL else SCORE_PINYIN_PREFIX_INITIALS
            } else {
                if (usedMultiCharSyllable) SCORE_PINYIN_MID_FULL else SCORE_PINYIN_MID_INITIALS
            }
        val wholeBonus = if (startToken == 0 && count == tokenCount) BONUS_WHOLE_TITLE else 0
        val matchedOrig = matchedTokens.copyOf(count)
        return MatchResult(baseScore + wholeBonus, mergeIndicesToRanges(matchedOrig))
    }

    private fun getOrBuildIndex(title: String): PinyinIndex {
        indexCache[title]?.let { return it }
        if (indexCache.size >= MAX_CACHE_ENTRIES) {
            indexCache.clear()
        }
        val built = buildIndex(title)
        indexCache[title] = built
        return built
    }

    private fun buildIndex(title: String): PinyinIndex {
        val lowerTitle = title.lowercase(Locale.ROOT)
        val syllablesList = ArrayList<Array<String>>(title.length)
        val rawCharsList = ArrayList<Char>(title.length)
        val origIndicesList = ArrayList<Int>(title.length)
        val isChineseList = ArrayList<Boolean>(title.length)
        var hasChinese = false

        val acroIndices = ArrayList<Int>(8)
        val acroChars = StringBuilder()

        for (i in title.indices) {
            val ch = title[i]
            val lowerCh = lowerTitle[i]
            if (Pinyin.isChinese(ch)) {
                hasChinese = true
                val poly = COMMON_POLYPHONES[ch]
                val syls =
                    poly ?: run {
                        val py = Pinyin.toPinyin(ch)?.lowercase(Locale.ROOT)
                        if (py.isNullOrEmpty()) arrayOf(lowerCh.toString()) else arrayOf(py)
                    }
                syllablesList.add(syls)
                rawCharsList.add(lowerCh)
                origIndicesList.add(i)
                isChineseList.add(true)
            } else if (ch.isLetterOrDigit()) {
                syllablesList.add(arrayOf(lowerCh.toString()))
                rawCharsList.add(lowerCh)
                origIndicesList.add(i)
                isChineseList.add(false)

                if (isWordBoundary(title, i)) {
                    acroIndices.add(i)
                    acroChars.append(lowerCh)
                }
            }
        }

        return PinyinIndex(
            title = title,
            lowerTitle = lowerTitle,
            syllables = syllablesList.toTypedArray(),
            rawChars = CharArray(rawCharsList.size) { rawCharsList[it] },
            origIndices = IntArray(origIndicesList.size) { origIndicesList[it] },
            isChineseToken = BooleanArray(isChineseList.size) { isChineseList[it] },
            hasChinese = hasChinese,
            latinAcronymIndices = IntArray(acroIndices.size) { acroIndices[it] },
            latinAcronymLower = acroChars.toString(),
        )
    }

    private fun isWordBoundary(title: String, index: Int): Boolean {
        if (index <= 0) return true
        val prev = title[index - 1]
        val curr = title[index]
        if (!prev.isLetterOrDigit()) return true
        if (prev.isLowerCase() && curr.isUpperCase()) return true
        if (Pinyin.isChinese(prev) && !Pinyin.isChinese(curr)) return true
        return false
    }

    private fun mergeIndicesToRanges(indices: IntArray): IntArray {
        if (indices.isEmpty()) return IntArray(0)
        val out = ArrayList<Int>(indices.size * 2)
        var start = indices[0]
        var end = start + 1
        for (i in 1 until indices.size) {
            val idx = indices[i]
            if (idx == end) {
                end = idx + 1
            } else {
                out.add(start)
                out.add(end)
                start = idx
                end = idx + 1
            }
        }
        out.add(start)
        out.add(end)
        return IntArray(out.size) { out[it] }
    }
}
