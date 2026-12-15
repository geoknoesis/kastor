// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.RdfErrorCode
import com.geoknoesis.kastor.rdf.RdfExtensionException

/**
 * Thrown when [SparqlParser] encounters invalid SPARQL 1.1/1.2 syntax.
 * Carries exact 1-based [line] and [column] coordinates for diagnostics and LLM repair loops.
 * Extends [RdfExtensionException] so callers catching [com.geoknoesis.kastor.rdf.RdfException] handle parse errors uniformly.
 */
public class SparqlParseException @JvmOverloads public constructor(
    public val line: Int,
    public val column: Int,
    message: String,
    public val query: String? = null,
) : RdfExtensionException("SPARQL parse error at line $line, column $column: $message", RdfErrorCode.QUERY_SYNTAX_ERROR)

internal enum class SparqlTokenKind {
    EOF,
    IDENT,          // keyword or bare word (e.g. SELECT, a, true, COUNT)
    IRI_REF,        // <http://...> (value = decoded IRI without angle brackets)
    PREFIXED_NAME,  // pfx:local or :local (value = raw "pfx:local")
    VAR,            // ?name or $name (value = name without ?/$)
    BNODE_LABEL,    // _:label (value = label without _:)
    STRING,         // "...", '...', """...""", '''...''' (value = unescaped string)
    LANG_TAG,       // @en, @en-US, @en--ltr (value = tag without @)
    INTEGER,        // 123
    DECIMAL,        // 12.34 or .5
    DOUBLE,         // 1e5, 1.2e-3
    LBRACE, RBRACE, // { }
    LPAREN, RPAREN, // ( )
    LBRACKET, RBRACKET, // [ ]
    TRIPLE_TERM_START, TRIPLE_TERM_END, // <<( )>>
    REIFIED_START, REIFIED_END,         // << >>
    TILDE,          // ~
    DOT, SEMICOLON, COMMA, // . ; ,
    CARET_CARET,    // ^^
    OR_OR,          // ||
    AND_AND,        // &&
    EQ, NE, LT, LTE, GT, GTE, // = != < <= > >=
    PLUS, MINUS, STAR, SLASH, // + - * /
    BANG, CARET, PIPE, QMARK, // ! ^ | ?
}

internal data class SparqlToken(
    val kind: SparqlTokenKind,
    val text: String,
    val line: Int,
    val column: Int,
)

/**
 * Zero-dependency W3C SPARQL 1.1/1.2 lexer with 1-based line and column tracking.
 */
internal class SparqlLexer(private val input: String) {
    private var pos: Int = 0
    private var line: Int = 1
    private var col: Int = 1
    private var lastKind: SparqlTokenKind? = null

    fun tokenize(): List<SparqlToken> {
        val tokens = mutableListOf<SparqlToken>()
        while (true) {
            skipWhitespaceAndComments()
            if (pos >= input.length) {
                tokens += SparqlToken(SparqlTokenKind.EOF, "", line, col)
                return tokens
            }
            val tok = nextToken()
            lastKind = tok.kind
            tokens += tok
        }
    }

    private fun peek(offset: Int = 0): Char? =
        if (pos + offset < input.length) input[pos + offset] else null

    private fun advance(): Char {
        val c = input[pos++]
        if (c == '\n') {
            line++
            col = 1
        } else {
            col++
        }
        return c
    }

    private fun skipWhitespaceAndComments() {
        while (pos < input.length) {
            val c = input[pos]
            when {
                c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\uFEFF' -> advance()
                c == '#' -> while (pos < input.length && input[pos] != '\n') advance()
                else -> return
            }
        }
    }

    private fun nextToken(): SparqlToken {
        val startLine = line
        val startCol = col
        val c = input[pos]

        readTripleOrMultiCharOperator(c, startLine, startCol)?.let { return it }
        if (c == '<' && looksLikeIriRef()) return readIriRef(startLine, startCol)
        if (c == '"' || c == '\'') return readString(startLine, startCol)
        if (c == '@') return readLangTag(startLine, startCol)
        if ((c == '?' || c == '$') && peek(1)?.let(::isVarStart) == true) return readVar(startLine, startCol)
        if (c == '_' && peek(1) == ':') return readBlankNodeLabel(startLine, startCol)
        if (c.isDigit() || (c == '.' && peek(1)?.isDigit() == true)) return readNumber(startLine, startCol)
        SINGLE_CHAR_TOKENS[c]?.let { kind ->
            advance()
            return SparqlToken(kind, c.toString(), startLine, startCol)
        }
        if (c == ':' || isPnCharsBase(c) || c == '_') return readIdentOrPrefixedName(startLine, startCol)
        throw SparqlParseException(startLine, startCol, "Unexpected character '$c'", input)
    }

    private fun readTripleOrMultiCharOperator(c: Char, startLine: Int, startCol: Int): SparqlToken? {
        val n1 = peek(1)
        val n2 = peek(2)
        if (c == '<' && n1 == '<' && n2 == '(') {
            advance(); advance(); advance()
            return SparqlToken(SparqlTokenKind.TRIPLE_TERM_START, "<<(", startLine, startCol)
        }
        if (c == ')' && n1 == '>' && n2 == '>') {
            advance(); advance(); advance()
            return SparqlToken(SparqlTokenKind.TRIPLE_TERM_END, ")>>", startLine, startCol)
        }
        if (n1 == null) return null
        val twoChar = TWO_CHAR_TOKENS["$c$n1"] ?: return null
        advance(); advance()
        return SparqlToken(twoChar, "$c$n1", startLine, startCol)
    }

    private fun readLangTag(startLine: Int, startCol: Int): SparqlToken {
        advance()
        val sb = StringBuilder()
        while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '-')) {
            sb.append(advance())
        }
        if (sb.isEmpty()) throw SparqlParseException(startLine, startCol, "Expected language tag after '@'", input)
        return SparqlToken(SparqlTokenKind.LANG_TAG, sb.toString(), startLine, startCol)
    }

    private fun readVar(startLine: Int, startCol: Int): SparqlToken {
        advance()
        val sb = StringBuilder()
        while (pos < input.length && isVarChar(input[pos])) sb.append(advance())
        return SparqlToken(SparqlTokenKind.VAR, sb.toString(), startLine, startCol)
    }

    private fun readBlankNodeLabel(startLine: Int, startCol: Int): SparqlToken {
        advance(); advance()
        val sb = StringBuilder()
        while (pos < input.length && isPnLocalChar(input[pos])) {
            if (input[pos] == '.' && peek(1)?.let(::isPnLocalChar) != true) break
            sb.append(advance())
        }
        if (sb.isEmpty()) throw SparqlParseException(startLine, startCol, "Expected blank node label after '_:'", input)
        return SparqlToken(SparqlTokenKind.BNODE_LABEL, sb.toString(), startLine, startCol)
    }

    private fun looksLikeIriRef(): Boolean {
        val start = pos + 1
        var i = start
        while (i < input.length) {
            val ch = input[i]
            if (ch == '>') {
                val candidate = input.substring(start, i)
                return isPlausibleIriRef(candidate)
            }
            if (isDisallowedIriChar(ch)) return false
            i++
        }
        return false
    }

    private fun isPlausibleIriRef(candidate: String): Boolean {
        if (candidate.contains("&&") || candidate.contains("||")) return false
        if (lastKind in OPERAND_TOKEN_KINDS) {
            // After an expression operand (e.g. `FILTER(?a<10&&?b>5)` or `1<2&&3>4`),
            // only treat `<...>` as an IRI_REF if it begins with an explicit URI scheme (`scheme:`).
            return hasUriSchemePrefix(candidate)
        }
        return true
    }

    private fun hasUriSchemePrefix(candidate: String): Boolean {
        val colon = candidate.indexOf(':')
        if (colon <= 0 || !candidate[0].isLetter()) return false
        for (i in 1 until colon) {
            val ch = candidate[i]
            if (!ch.isLetterOrDigit() && ch != '+' && ch != '-' && ch != '.') return false
        }
        return true
    }

    private fun isDisallowedIriChar(ch: Char): Boolean =
        ch <= ' ' || ch == '<' || ch == '"' || ch == '{' || ch == '}' || ch == '|' || ch == '^' || ch == '`'

    private fun readIriRef(startLine: Int, startCol: Int): SparqlToken {
        advance() // '<'
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = advance()
            if (ch == '>') return SparqlToken(SparqlTokenKind.IRI_REF, sb.toString(), startLine, startCol)
            if (ch == '\\') {
                sb.append(readUnicodeEscape(startLine, startCol))
            } else if (isDisallowedIriChar(ch)) {
                throw SparqlParseException(line, col, "Illegal character '$ch' in IRI reference", input)
            } else {
                sb.append(ch)
            }
        }
        throw SparqlParseException(startLine, startCol, "Unterminated IRI reference", input)
    }

    private fun readString(startLine: Int, startCol: Int): SparqlToken {
        val quote = advance()
        val longString = peek(0) == quote && peek(1) == quote
        if (longString) { advance(); advance() }
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = advance()
            if (ch == '\\') {
                sb.append(readStringEscape(startLine, startCol))
            } else if (ch == quote) {
                if (!longString) return SparqlToken(SparqlTokenKind.STRING, sb.toString(), startLine, startCol)
                if (peek(0) == quote && peek(1) == quote) {
                    advance(); advance()
                    return SparqlToken(SparqlTokenKind.STRING, sb.toString(), startLine, startCol)
                }
                sb.append(ch)
            } else if (!longString && (ch == '\n' || ch == '\r')) {
                throw SparqlParseException(startLine, startCol, "Unterminated string literal", input)
            } else {
                sb.append(ch)
            }
        }
        throw SparqlParseException(startLine, startCol, "Unterminated string literal", input)
    }

    private fun readStringEscape(startLine: Int, startCol: Int): String {
        if (pos >= input.length) throw SparqlParseException(line, col, "Unterminated escape sequence in string literal", input)
        return when (val esc = advance()) {
            't' -> "\t"
            'b' -> "\b"
            'n' -> "\n"
            'r' -> "\r"
            'f' -> "\u000C"
            '"' -> "\""
            '\'' -> "'"
            '\\' -> "\\"
            'u' -> readHexCodePoint(4, startLine, startCol)
            'U' -> readHexCodePoint(8, startLine, startCol)
            else -> throw SparqlParseException(line, col, "Invalid escape '\\$esc' in string literal", input)
        }
    }

    private fun readUnicodeEscape(startLine: Int, startCol: Int): String {
        if (pos >= input.length) throw SparqlParseException(startLine, startCol, "Unterminated unicode escape", input)
        return when (val kind = advance()) {
            'u' -> readHexCodePoint(4, startLine, startCol)
            'U' -> readHexCodePoint(8, startLine, startCol)
            else -> throw SparqlParseException(line, col, "Expected \\u or \\U escape in IRI, got '\\$kind'", input)
        }
    }

    private fun readHexCodePoint(digits: Int, startLine: Int, startCol: Int): String {
        val hex = StringBuilder(digits)
        repeat(digits) {
            if (pos >= input.length) throw SparqlParseException(startLine, startCol, "Truncated unicode escape", input)
            val h = advance()
            if (!isHex(h)) throw SparqlParseException(line, col, "Invalid hex digit '$h' in unicode escape", input)
            hex.append(h)
        }
        return String(Character.toChars(hex.toString().toInt(16)))
    }

    private fun readNumber(startLine: Int, startCol: Int): SparqlToken {
        val sb = StringBuilder()
        var isDecimal = false
        var isDouble = false
        while (pos < input.length && input[pos].isDigit()) sb.append(advance())
        if (pos < input.length && input[pos] == '.' && peek(1)?.isDigit() == true) {
            isDecimal = true
            sb.append(advance())
            while (pos < input.length && input[pos].isDigit()) sb.append(advance())
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isDouble = true
            sb.append(advance())
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) sb.append(advance())
            val expStart = sb.length
            while (pos < input.length && input[pos].isDigit()) sb.append(advance())
            if (sb.length == expStart) throw SparqlParseException(line, col, "Expected exponent digits in numeric literal", input)
        }
        val kind = when {
            isDouble -> SparqlTokenKind.DOUBLE
            isDecimal -> SparqlTokenKind.DECIMAL
            else -> SparqlTokenKind.INTEGER
        }
        return SparqlToken(kind, sb.toString(), startLine, startCol)
    }

    private fun readIdentOrPrefixedName(startLine: Int, startCol: Int): SparqlToken {
        val sb = StringBuilder()
        if (input[pos] != ':') {
            while (pos < input.length && isPnPrefixChar(input[pos])) {
                if (input[pos] == '.' && peek(1)?.let { isPnPrefixChar(it) || it == ':' } != true) break
                sb.append(advance())
            }
        }
        if (pos < input.length && input[pos] == ':') {
            sb.append(advance())
            readPnLocal(sb)
            return SparqlToken(SparqlTokenKind.PREFIXED_NAME, sb.toString(), startLine, startCol)
        }
        return SparqlToken(SparqlTokenKind.IDENT, sb.toString(), startLine, startCol)
    }

    private fun readPnLocal(sb: StringBuilder) {
        while (pos < input.length) {
            val ch = input[pos]
            if (ch == '\\' && peek(1) != null) {
                advance(); sb.append(advance())
            } else if (ch == '%' && peek(1)?.let(::isHex) == true && peek(2)?.let(::isHex) == true) {
                sb.append(advance()); sb.append(advance()); sb.append(advance())
            } else if (isPnLocalChar(ch)) {
                if (ch == '.' && peek(1)?.let { isPnLocalChar(it) || it == '\\' || it == '%' } != true) break
                sb.append(advance())
            } else {
                break
            }
        }
    }

    private fun isHex(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
    private fun isVarStart(c: Char): Boolean = c.isLetterOrDigit() || c == '_'
    private fun isVarChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '\u00B7'
    private fun isPnCharsBase(c: Char): Boolean = c.isLetter()
    private fun isPnPrefixChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '-' || c == '.'
    private fun isPnLocalChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == ':'

    private companion object {
        val OPERAND_TOKEN_KINDS = setOf(
            SparqlTokenKind.VAR,
            SparqlTokenKind.INTEGER,
            SparqlTokenKind.DECIMAL,
            SparqlTokenKind.DOUBLE,
            SparqlTokenKind.STRING,
            SparqlTokenKind.RPAREN,
            SparqlTokenKind.RBRACKET,
            SparqlTokenKind.LANG_TAG,
        )
        val TWO_CHAR_TOKENS = mapOf(
            "<<" to SparqlTokenKind.REIFIED_START,
            ">>" to SparqlTokenKind.REIFIED_END,
            "^^" to SparqlTokenKind.CARET_CARET,
            "||" to SparqlTokenKind.OR_OR,
            "&&" to SparqlTokenKind.AND_AND,
            "!=" to SparqlTokenKind.NE,
            "<=" to SparqlTokenKind.LTE,
            ">=" to SparqlTokenKind.GTE,
        )
        val SINGLE_CHAR_TOKENS = mapOf(
            '{' to SparqlTokenKind.LBRACE,
            '}' to SparqlTokenKind.RBRACE,
            '(' to SparqlTokenKind.LPAREN,
            ')' to SparqlTokenKind.RPAREN,
            '[' to SparqlTokenKind.LBRACKET,
            ']' to SparqlTokenKind.RBRACKET,
            '~' to SparqlTokenKind.TILDE,
            '.' to SparqlTokenKind.DOT,
            ';' to SparqlTokenKind.SEMICOLON,
            ',' to SparqlTokenKind.COMMA,
            '=' to SparqlTokenKind.EQ,
            '<' to SparqlTokenKind.LT,
            '>' to SparqlTokenKind.GT,
            '+' to SparqlTokenKind.PLUS,
            '-' to SparqlTokenKind.MINUS,
            '*' to SparqlTokenKind.STAR,
            '/' to SparqlTokenKind.SLASH,
            '!' to SparqlTokenKind.BANG,
            '^' to SparqlTokenKind.CARET,
            '|' to SparqlTokenKind.PIPE,
            '?' to SparqlTokenKind.QMARK,
        )
    }
}
