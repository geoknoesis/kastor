// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import java.text.Normalizer
import java.util.Locale

/**
 * Pure-JVM text normalization and pre-tokenization stages for [WordPieceTokenizer],
 * matching HuggingFace `BertNormalizer` and `BertPreTokenizer` semantics.
 */
internal object WordPieceTextPipeline {
    fun bertNormalize(
        text: String,
        cleanText: Boolean,
        handleChineseChars: Boolean,
        stripAccents: Boolean,
        lowercase: Boolean,
    ): String {
        var current = text
        if (cleanText) current = cleanBertText(current)
        if (handleChineseChars) current = padChineseChars(current)
        if (stripAccents) current = stripAccents(current)
        if (lowercase) current = current.lowercase(Locale.ROOT)
        return current
    }

    fun stripAccents(text: String): String {
        val nfd = Normalizer.normalize(text, Normalizer.Form.NFD)
        val sb = StringBuilder(nfd.length)
        var i = 0
        while (i < nfd.length) {
            val cp = nfd.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.getType(cp) != Character.NON_SPACING_MARK.toInt()) {
                sb.appendCodePoint(cp)
            }
        }
        return sb.toString()
    }

    fun bertPreTokenize(text: String): List<String> {
        val tokens = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when {
                isWhitespaceChar(cp) -> flushToken(current, tokens)
                isBertPunctuation(cp) -> {
                    flushToken(current, tokens)
                    tokens.add(String(Character.toChars(cp)))
                }
                else -> current.appendCodePoint(cp)
            }
        }
        flushToken(current, tokens)
        return tokens
    }

    fun whitespaceSplit(text: String): List<String> {
        val tokens = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (isWhitespaceChar(cp)) flushToken(current, tokens) else current.appendCodePoint(cp)
        }
        flushToken(current, tokens)
        return tokens
    }

    fun punctuationSplit(text: String): List<String> {
        val tokens = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (isBertPunctuation(cp)) {
                flushToken(current, tokens)
                tokens.add(String(Character.toChars(cp)))
            } else {
                current.appendCodePoint(cp)
            }
        }
        flushToken(current, tokens)
        return tokens
    }

    private fun cleanBertText(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == 0 || cp == 0xFFFD || isControlChar(cp)) continue
            if (isWhitespaceChar(cp)) {
                sb.append(' ')
            } else {
                sb.appendCodePoint(cp)
            }
        }
        return sb.toString()
    }

    private fun padChineseChars(text: String): String {
        val sb = StringBuilder(text.length + 16)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (isChineseChar(cp)) {
                sb.append(' ').appendCodePoint(cp).append(' ')
            } else {
                sb.appendCodePoint(cp)
            }
        }
        return sb.toString()
    }

    private fun flushToken(buf: StringBuilder, out: MutableList<String>) {
        if (buf.isNotEmpty()) {
            out.add(buf.toString())
            buf.setLength(0)
        }
    }

    private fun isWhitespaceChar(cp: Int): Boolean =
        cp == ' '.code || cp == '\t'.code || cp == '\n'.code || cp == '\r'.code ||
            Character.getType(cp) == Character.SPACE_SEPARATOR.toInt()

    private fun isControlChar(cp: Int): Boolean {
        if (cp == '\t'.code || cp == '\n'.code || cp == '\r'.code) return false
        val type = Character.getType(cp)
        return type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt()
    }

    private fun isChineseChar(cp: Int): Boolean =
        (cp in 0x4E00..0x9FFF) ||
            (cp in 0x3400..0x4DBF) ||
            (cp in 0x20000..0x2A6DF) ||
            (cp in 0x2A700..0x2B73F) ||
            (cp in 0x2B740..0x2B81F) ||
            (cp in 0x2B820..0x2CEAF) ||
            (cp in 0xF900..0xFAFF) ||
            (cp in 0x2F800..0x2FA1F)

    private fun isBertPunctuation(cp: Int): Boolean {
        if ((cp in 33..47) || (cp in 58..64) || (cp in 91..96) || (cp in 123..126)) return true
        return when (Character.getType(cp)) {
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt(),
            -> true
            else -> false
        }
    }
}
