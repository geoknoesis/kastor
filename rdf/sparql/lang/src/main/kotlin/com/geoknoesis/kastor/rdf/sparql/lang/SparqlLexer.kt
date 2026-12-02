// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

/**
 * Thrown when [SparqlParser] encounters invalid SPARQL 1.1/1.2 syntax.
 * Carries exact 1-based [line] and [column] coordinates for diagnostics and LLM repair loops.
 */
public class SparqlParseException public constructor(
    public val line: Int,
    public val column: Int,
    message: String,
) : IllegalArgumentException("SPARQL parse error at line $line, column $column: $message")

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

    fun tokenize(): List<SparqlToken> {
        val tokens = mutableListOf<SparqlToken>()
        while (true) {
            skipWhitespaceAndComments()
            if (pos >= input.length) {
                tokens += SparqlToken(SparqlTokenKind.EOF, "", line, col)
                return tokens
            }
            tokens += nextToken()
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
                c == '#' -> {
                    while (pos < input.length && input[pos] != '\n') advance()
                }
                else -> return
            }
        }
    }

    private fun nextToken(): SparqlToken {
        val startLine = line
        val startCol = col
        val c = input[pos]

        // IRI ref: <...> (distinguish from < or <= comparison operator)
        if (c == '<' && looksLikeIriRef()) {
            return readIriRef(startLine, startCol)
        }

        // String literals: "...", '...', """...""", '''...'''
        if (c == '"' || c == '\'') {
            return readString(startLine, startCol)
        }

        // Language tag: @en, @en-US, @en--ltr
        if (c == '@') {
            advance()
            val sb = StringBuilder()
            while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '-')) {
                sb.append(advance())
            }
            if (sb.isEmpty()) throw SparqlParseException(startLine, startCol, "Expected language tag after '@'")
            return SparqlToken(SparqlTokenKind.LANG_TAG, sb.toString(), startLine, startCol)
        }

        // Variables: ?var or $var (note: bare '?' after a path atom is QMARK!)
        if ((c == '?' || c == '$') && peek(1)?.let(::isVarStart) == true) {
            advance()
            val sb = StringBuilder()
            while (pos < input.length && isVarChar(input[pos])) {
                sb.append(advance())
            }
            return SparqlToken(SparqlTokenKind.VAR, sb.toString(), startLine, startCol)
        }

        // Blank node label: _:label
        if (c == '_' && peek(1) == ':') {
            advance(); advance()
            val sb = StringBuilder()
            while (pos < input.length && isPnLocalChar(input[pos])) {
                if (input[pos] == '.' && peek(1)?.let(::isPnLocalChar) != true) break
                sb.append(advance())
            }
            if (sb.isEmpty()) throw SparqlParseException(startLine, startCol, "Expected blank node label after '_:'")
            return SparqlToken(SparqlTokenKind.BNODE_LABEL, sb.toString(), startLine, startCol)
        }

        // Numbers: 123, 12.34, .5, 1e-3
        if (c.isDigit() || (c == '.' && peek(1)?.isDigit() == true)) {
            return readNumber(startLine, startCol)
        }

        // Two-character operators
        val n = peek(1)
        when {
            c == '^' && n == '^' -> { advance(); advance(); return SparqlToken(SparqlTokenKind.CARET_CARET, "^^", startLine, startCol) }
            c == '|' && n == '|' -> { advance(); advance(); return SparqlToken(SparqlTokenKind.OR_OR, "||", startLine, startCol) }
            c == '&' && n == '&' -> { advance(); advance(); return SparqlToken(SparqlTokenKind.AND_AND, "&&", startLine, startCol) }
            c == '!' && n == '=' -> { advance(); advance(); return SparqlToken(SparqlTokenKind.NE, "!=", startLine, startCol) }
            c == '<' && n == '=' -> { advance(); advance(); return SparqlToken(SparqlTokenKind.LTE, "<=", startLine, startCol) }
            c == '>' && n == '=' -> { advance(); advance(); return SparqlToken(SparqlTokenKind.GTE, ">=", startLine, startCol) }
        }

        // Single-character punctuation/operators
        val singleKind = when (c) {
            '{' -> SparqlTokenKind.LBRACE
            '}' -> SparqlTokenKind.RBRACE
            '(' -> SparqlTokenKind.LPAREN
            ')' -> SparqlTokenKind.RPAREN
            '[' -> SparqlTokenKind.LBRACKET
            ']' -> SparqlTokenKind.RBRACKET
            '.' -> SparqlTokenKind.DOT
            ';' -> SparqlTokenKind.SEMICOLON
            ',' -> SparqlTokenKind.COMMA
            '=' -> SparqlTokenKind.EQ
            '<' -> SparqlTokenKind.LT
            '>' -> SparqlTokenKind.GT
            '+' -> SparqlTokenKind.PLUS
            '-' -> SparqlTokenKind.MINUS
            '*' -> SparqlTokenKind.STAR
            '/' -> SparqlTokenKind.SLASH
            '!' -> SparqlTokenKind.BANG
            '^' -> SparqlTokenKind.CARET
            '|' -> SparqlTokenKind.PIPE
            '?' -> SparqlTokenKind.QMARK
            else -> null
        }
        if (singleKind != null) {
            advance()
            return SparqlToken(singleKind, c.toString(), startLine, startCol)
        }

        // Empty-prefix name (:local or bare :) or prefixed name (pfx:local) or keyword/identifier
        if (c == ':' || isPnCharsBase(c) || c == '_') {
            return readIdentOrPrefixedName(startLine, startCol)
        }

        throw SparqlParseException(startLine, startCol, "Unexpected character '$c'")
    }

    private fun looksLikeIriRef(): Boolean {
        // Scan ahead until '>' or disallowed IRI char (whitespace, '<', '"', '{', '}', '|', '^', '`')
        var i = pos + 1
        while (i < input.length) {
            val ch = input[i]
            if (ch == '>') return true
            if (ch <= ' ' || ch == '<' || ch == '"' || ch == '{' || ch == '}' || ch == '|' || ch == '^' || ch == '`') {
                return false
            }
            i++
        }
        return false
    }

    private fun readIriRef(startLine: Int, startCol: Int): SparqlToken {
        advance() // '<'
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = advance()
            if (ch == '>') return SparqlToken(SparqlTokenKind.IRI_REF, sb.toString(), startLine, startCol)
            if (ch == '\\') {
                sb.append(readUnicodeEscape(startLine, startCol))
            } else if (ch <= ' ' || ch == '<' || ch == '"' || ch == '{' || ch == '}' || ch == '|' || ch == '^' || ch == '`') {
                throw SparqlParseException(line, col, "Illegal character '$ch' in IRI reference")
            } else {
                sb.append(ch)
            }
        }
        throw SparqlParseException(startLine, startCol, "Unterminated IRI reference")
    }

    private fun readString(startLine: Int, startCol: Int): SparqlToken {
        val quote = advance()
        val longString = peek(0) == quote && peek(1) == quote
        if (longString) {
            advance(); advance()
        }
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = advance()
            if (ch == '\\') {
                if (pos >= input.length) throw SparqlParseException(line, col, "Unterminated escape sequence in string literal")
                when (val esc = advance()) {
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    'f' -> sb.append('\u000C')
                    '"' -> sb.append('"')
                    '\'' -> sb.append('\'')
                    '\\' -> sb.append('\\')
                    'u' -> sb.append(readHexCodePoint(4, startLine, startCol))
                    'U' -> sb.append(readHexCodePoint(8, startLine, startCol))
                    else -> throw SparqlParseException(line, col, "Invalid escape '\\$esc' in string literal")
                }
            } else if (ch == quote) {
                if (!longString) {
                    return SparqlToken(SparqlTokenKind.STRING, sb.toString(), startLine, startCol)
                }
                if (peek(0) == quote && peek(1) == quote) {
                    advance(); advance()
                    return SparqlToken(SparqlTokenKind.STRING, sb.toString(), startLine, startCol)
                }
                sb.append(ch)
            } else if (!longString && (ch == '\n' || ch == '\r')) {
                throw SparqlParseException(startLine, startCol, "Unterminated string literal")
            } else {
                sb.append(ch)
            }
        }
        throw SparqlParseException(startLine, startCol, "Unterminated string literal")
    }

    private fun readUnicodeEscape(startLine: Int, startCol: Int): String {
        if (pos >= input.length) throw SparqlParseException(startLine, startCol, "Unterminated unicode escape")
        return when (val kind = advance()) {
            'u' -> readHexCodePoint(4, startLine, startCol)
            'U' -> readHexCodePoint(8, startLine, startCol)
            else -> throw SparqlParseException(line, col, "Expected \\u or \\U escape in IRI, got '\\$kind'")
        }
    }

    private fun readHexCodePoint(digits: Int, startLine: Int, startCol: Int): String {
        val hex = StringBuilder(digits)
        repeat(digits) {
            if (pos >= input.length) throw SparqlParseException(startLine, startCol, "Truncated unicode escape")
            val h = advance()
            if (h !in '0'..'9' && h !in 'a'..'f' && h !in 'A'..'F') {
                throw SparqlParseException(line, col, "Invalid hex digit '$h' in unicode escape")
            }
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
            if (sb.length == expStart) throw SparqlParseException(line, col, "Expected exponent digits in numeric literal")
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
            sb.append(advance()) // ':'
            while (pos < input.length) {
                val ch = input[pos]
                if (ch == '\\' && peek(1) != null) {
                    advance()
                    sb.append(advance())
                } else if (ch == '%' && peek(1)?.let(::isHex) == true && peek(2)?.let(::isHex) == true) {
                    sb.append(advance()); sb.append(advance()); sb.append(advance())
                } else if (isPnLocalChar(ch)) {
                    if (ch == '.' && peek(1)?.let { isPnLocalChar(it) || it == '\\' || it == '%' } != true) break
                    sb.append(advance())
                } else {
                    break
                }
            }
            return SparqlToken(SparqlTokenKind.PREFIXED_NAME, sb.toString(), startLine, startCol)
        }
        return SparqlToken(SparqlTokenKind.IDENT, sb.toString(), startLine, startCol)
    }

    private fun isHex(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
    private fun isVarStart(c: Char): Boolean = c.isLetterOrDigit() || c == '_'
    private fun isVarChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '\u00B7'
    private fun isPnCharsBase(c: Char): Boolean = c.isLetter()
    private fun isPnPrefixChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '-' || c == '.'
    private fun isPnLocalChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == ':'
}
