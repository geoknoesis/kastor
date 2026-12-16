// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.internal

/**
 * **Not public API.** Finds a numeric or typed literal of too many digits in SPARQL text before a provider parses it:
 * a SPARQL parser (or the store it writes to) turns a numeric literal into a value, with `BigInteger` / `BigDecimal`,
 * in time quadratic in its digits.
 *
 * Scanning is token-aware so plain string literals (such as `"9".repeat(40_000)` or `"999..."^^xsd:string`), comments,
 * IRIs, variables, prefixed names, and blank-node labels are never rejected. Only:
 * 1. unquoted numeric literals (`123...`, `123....5`, `.123...`, `123...e10`), and
 * 2. quoted string literals (`"..."`, `'...'`, `"""..."""`, `'''...'''`) followed by `^^` and a datatype IRI or
 *    prefixed name (excluding explicit absolute IRIs of non-numeric/linear datatypes such as `xsd:string` or
 *    `xsd:double`)
 * are checked.
 *
 * The digits are counted on the text as a SPARQL parser reads it: a `\u` escape (four hex digits) or a `\U` escape
 * (eight) counts as the character it stands for, a run of digits continues across one `.` and one exponent marker
 * (`e`/`E`, with its sign), and every Unicode decimal digit counts (`Character.digit(c, 10)`).
 */
@InternalSparqlContractApi
public object SparqlNumberText {

    /** Explicit absolute datatype IRIs whose lexical forms are never valued in superlinear time. */
    private val SAFE_DATATYPES: Set<String> = setOf(
        "http://www.w3.org/2001/XMLSchema#string",
        "http://www.w3.org/2001/XMLSchema#normalizedString",
        "http://www.w3.org/2001/XMLSchema#token",
        "http://www.w3.org/2001/XMLSchema#language",
        "http://www.w3.org/2001/XMLSchema#Name",
        "http://www.w3.org/2001/XMLSchema#NCName",
        "http://www.w3.org/2001/XMLSchema#NMTOKEN",
        "http://www.w3.org/2001/XMLSchema#anyURI",
        "http://www.w3.org/2001/XMLSchema#double",
        "http://www.w3.org/2001/XMLSchema#float",
        "http://www.w3.org/2001/XMLSchema#boolean",
        "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString",
        "http://www.w3.org/1999/02/22-rdf-syntax-ns#dirLangString",
    )

    /** The index of the first character of the first number of [sparql] with more than [limit] digits, or -1. */
    @JvmStatic
    public fun numberLongerThan(sparql: String, limit: Int): Int = Scanner(sparql, limit).scan()

    private class Scanner(private val text: String, private val limit: Int) {
        private var pos = 0
        // High-water mark of the furthest index proven unreachable from any prefix colon (`:`),
        // guaranteeing strictly O(N) scanning on long hyphenated or dotted non-prefixed tokens.
        private var noPrefixColonUntil = -1

        fun scan(): Int {
            while (pos < text.length) {
                val start = pos
                val c = readDecoded()
                val found = when {
                    c == '#'.code -> { skipComment(); -1 }
                    c == '"'.code || c == '\''.code -> scanString(c)
                    c == '<'.code -> { skipIriRefIfValid(); -1 }
                    c == '?'.code || c == '$'.code -> { skipVariableName(); -1 }
                    Character.digit(c, 10) >= 0 -> scanUnquotedNumber(start, c, initialPoint = false)
                    c == '.'.code -> scanLeadingDotNumber(start)
                    c == ':'.code || c == '_'.code || Character.isLetter(c) -> { skipNameOrPrefix(c); -1 }
                    else -> -1
                }
                if (found >= 0) return found
            }
            return -1
        }

        private fun scanLeadingDotNumber(start: Int): Int {
            val saved = pos
            val next = peekDecoded()
            if (next < 0 || Character.digit(next, 10) < 0) return -1
            pos = saved
            return scanUnquotedNumber(start, '.'.code, initialPoint = true)
        }

        private fun scanUnquotedNumber(start: Int, first: Int, initialPoint: Boolean): Int {
            val run = DigitRun()
            val firstDigits = if (initialPoint) run.startWithPoint() else run.next(first)
            if (firstDigits > limit) return start
            while (pos < text.length) {
                val before = pos
                val c = readDecoded()
                val digits = run.nextIfContinues(c)
                if (digits < 0) {
                    pos = before
                    break
                }
                if (digits > limit) return start
            }
            return -1
        }

        private fun scanString(quote: Int): Int {
            val triple = consumeTripleQuoteTail(quote)
            val exceededAt = scanStringBody(quote, triple)
            return if (exceededAt >= 0 && hasBoundedDatatype()) exceededAt else -1
        }

        private fun consumeTripleQuoteTail(quote: Int): Boolean {
            val saved = pos
            if (pos < text.length && readDecoded() == quote && pos < text.length && readDecoded() == quote) return true
            pos = saved
            return false
        }

        private fun scanStringBody(quote: Int, triple: Boolean): Int {
            val run = DigitRun()
            var runStart = -1
            var exceededAt = -1
            while (pos < text.length) {
                val charStart = pos
                if (text[pos] == '\\') {
                    val esc = escapeAt(text, pos)
                    if (esc != null) {
                        pos = esc.second
                        val digits = run.next(esc.first)
                        if (digits == 1) runStart = charStart
                        if (digits > limit && exceededAt < 0) exceededAt = runStart
                    } else {
                        pos = (pos + 2).coerceAtMost(text.length)
                        run.reset()
                    }
                    continue
                }
                val c = text.codePointAt(pos)
                if (!triple && (c == '\n'.code || c == '\r'.code)) break
                if (c == quote) {
                    if (!triple) { pos++; break }
                    val qEnd = quoteRunEnd(pos, quote)
                    pos = qEnd
                    if (qEnd - charStart >= 3) break
                    run.reset()
                    continue
                }
                pos += Character.charCount(c)
                val digits = run.next(c)
                if (digits == 1) runStart = charStart
                if (digits > limit && exceededAt < 0) exceededAt = runStart
            }
            return exceededAt
        }

        private fun quoteRunEnd(start: Int, quote: Int): Int {
            var i = start
            while (i < text.length && text[i].code == quote) i++
            return i
        }

        private fun hasBoundedDatatype(): Boolean {
            val saved = pos
            skipWhitespaceAndComments()
            if (pos >= text.length || readDecoded() != '^'.code) { pos = saved; return false }
            if (pos >= text.length || readDecoded() != '^'.code) { pos = saved; return false }
            skipWhitespaceAndComments()
            if (pos >= text.length) { pos = saved; return false }
            val dtStart = readDecoded()
            return when {
                dtStart == '<'.code -> {
                    val iri = readIriRefText()
                    iri == null || iri !in SAFE_DATATYPES
                }
                dtStart == ':'.code -> { skipLocalName(); true }
                Character.isLetter(dtStart) || dtStart == '_'.code -> hasPrefixedDatatype().also { if (!it) pos = saved }
                else -> { pos = saved; false }
            }
        }

        private fun readIriRefText(): String? {
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = readDecoded()
                if (c == '>'.code) return sb.toString()
                if (isDisallowedIriChar(c)) return null
                if (sb.length <= 128) sb.appendCodePoint(c)
            }
            return null
        }

        private fun hasPrefixedDatatype(): Boolean {
            val colonAfter = findPrefixColon()
            if (colonAfter < 0) return false
            pos = colonAfter
            skipLocalName()
            return true
        }

        private fun skipWhitespaceAndComments() {
            while (pos < text.length) {
                val before = pos
                val c = readDecoded()
                when {
                    c == '#'.code -> skipComment()
                    c == ' '.code || c == '\t'.code || c == '\r'.code || c == '\n'.code -> Unit
                    else -> { pos = before; return }
                }
            }
        }

        private fun skipComment() {
            while (pos < text.length) {
                val c = readDecoded()
                if (c == '\n'.code || c == '\r'.code) return
            }
        }

        private fun skipIriRefIfValid() {
            val saved = pos
            while (pos < text.length) {
                val c = readDecoded()
                if (c == '>'.code) return
                if (isDisallowedIriChar(c)) { pos = saved; return }
            }
            pos = saved
        }

        private fun skipVariableName() {
            while (pos < text.length) {
                val before = pos
                val c = readDecoded()
                if (!isVarNameChar(c)) { pos = before; return }
            }
        }

        private fun skipNameOrPrefix(first: Int) {
            if (first == ':'.code) {
                skipLocalName()
                return
            }
            while (pos < text.length) {
                val before = pos
                val c = readDecoded()
                if (!(Character.isLetterOrDigit(c) || c == '_'.code)) { pos = before; break }
            }
            val colonAfter = findPrefixColon()
            if (colonAfter >= 0) {
                pos = colonAfter
                skipLocalName()
            }
        }

        /** If the characters from [pos] form a SPARQL prefix tail ending in `:`, returns the index after `:`, else -1. */
        private fun findPrefixColon(): Int {
            if (pos < noPrefixColonUntil) return -1
            val saved = pos
            while (pos < text.length) {
                val before = pos
                val c = readDecoded()
                if (c == ':'.code) {
                    val after = pos
                    pos = saved
                    return after
                }
                if (!isPrefixChar(c)) {
                    if (before > noPrefixColonUntil) noPrefixColonUntil = before
                    pos = saved
                    return -1
                }
            }
            noPrefixColonUntil = text.length
            pos = saved
            return -1
        }

        private fun skipLocalName() {
            while (pos < text.length) {
                val before = pos
                if (text[pos] == '\\' && escapeAt(text, pos) == null) {
                    pos = (pos + 2).coerceAtMost(text.length)
                    continue
                }
                val c = readDecoded()
                if (!isLocalNameChar(c)) { pos = before; return }
            }
        }

        private fun peekDecoded(): Int {
            if (pos >= text.length) return -1
            val saved = pos
            val c = readDecoded()
            pos = saved
            return c
        }

        private fun readDecoded(): Int {
            val esc = escapeAt(text, pos)
            if (esc != null) {
                pos = esc.second
                return esc.first
            }
            val cp = text.codePointAt(pos)
            pos += Character.charCount(cp)
            return cp
        }
    }

    private class DigitRun {
        private var digits = 0
        private var point = false
        private var exponent = false
        private var previous = -1

        fun reset() {
            digits = 0
            point = false
            exponent = false
            previous = -1
        }

        fun startWithPoint(): Int {
            digits = 0
            point = true
            exponent = false
            previous = '.'.code
            return 0
        }

        /** The digit count after [c], resetting when [c] cannot continue a number. */
        fun next(c: Int): Int {
            val continued = nextIfContinues(c)
            if (continued >= 0) return continued
            reset()
            previous = c
            return 0
        }

        /** The digit count after [c] if [c] continues a numeric literal, or -1 if it ends the literal. */
        fun nextIfContinues(c: Int): Int {
            when {
                Character.digit(c, 10) >= 0 -> digits++
                c == '.'.code && digits > 0 && !point && !exponent -> point = true
                (c == 'e'.code || c == 'E'.code) && digits > 0 && !exponent -> exponent = true
                (c == '+'.code || c == '-'.code) && (previous == 'e'.code || previous == 'E'.code) && exponent -> Unit
                else -> return -1
            }
            previous = c
            return digits
        }
    }

    private fun isDisallowedIriChar(c: Int): Boolean =
        c <= 0x20 || c == '<'.code || c == '"'.code || c == '{'.code || c == '}'.code ||
            c == '|'.code || c == '^'.code || c == '`'.code || c == '\\'.code

    private fun isVarNameChar(c: Int): Boolean =
        Character.isLetterOrDigit(c) || c == '_'.code || c == 0x00B7 || c in 0x0300..0x036F || c in 0x203F..0x2040

    private fun isPrefixChar(c: Int): Boolean =
        isVarNameChar(c) || c == '-'.code || c == '.'.code

    private fun isLocalNameChar(c: Int): Boolean =
        isPrefixChar(c) || c == ':'.code || c == '%'.code

    /** The code point of the `\u` / `\U` escape at [index] of [text] and the index after it, or null for none. */
    private fun escapeAt(text: String, index: Int): Pair<Int, Int>? {
        if (text[index] != '\\' || index + 1 >= text.length) return null
        var i = index + 1
        val hexDigits = when (text[i]) {
            'u' -> { while (i < text.length && text[i] == 'u') i++; 4 }
            'U' -> { i++; 8 }
            else -> return null
        }
        if (i + hexDigits > text.length) return null
        val hex = text.substring(i, i + hexDigits)
        if (!hex.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
        val code = hex.toLongOrNull(16)?.takeIf { it <= Int.MAX_VALUE }?.toInt() ?: return null
        return code to i + hexDigits
    }
}
