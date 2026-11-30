// SPDX-License-Identifier: Apache-2.0
@file:JvmName("RdfTerms")
@file:JvmMultifileClass

package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.Year
import java.time.YearMonth
import java.util.Base64

/**
 * Represents a literal value in RDF.
 *
 * Literals are used to represent data values such as strings, numbers, dates, etc.
 * They can only appear as objects in RDF triples, never as subjects.
 *
 * The literal consists of:
 * - [lexical]: The string representation of the value
 * - [datatype]: The IRI that identifies the data type (e.g., xsd:string, xsd:integer)
 *
 * @property lexical The string representation of the literal value
 * @property datatype The IRI identifying the data type
 * @see [RdfTerm]
 */
public sealed interface Literal : RdfTerm {
    public val lexical: String
    public val datatype: Iri

    public companion object {
        /**
         * Creates a literal from a lexical value and a datatype IRI.
         *
         * The lexical form is always preserved: RDF terms with different lexical forms are
         * different terms even when they denote the same value, and ill-typed literals are
         * legal RDF. For `xsd:boolean` the singletons [TrueLiteral] / [FalseLiteral] are
         * returned only for the exact lexical forms `"true"` / `"false"`; use
         * [booleanValue] to interpret `"1"` / `"0"`.
         *
         * @param lexical The string representation of the value
         * @param datatype The IRI identifying the data type (defaults to xsd:string)
         * @return A new [Literal] with the specified datatype
         * @throws IllegalArgumentException for the datatypes `rdf:langString` and `rdf:dirLangString`: a literal of
         *   those datatypes needs a language tag, use `Literal(lexical, lang)` or [LangString]
         */
        public operator fun invoke(lexical: String, datatype: Iri = XSD.string): Literal {
            if (datatype == XSD.boolean) {
                if (lexical == "true") return TrueLiteral
                if (lexical == "false") return FalseLiteral
            }
            return TypedLiteral(lexical, datatype)
        }

        /** Creates a literal with automatic type inference from Kotlin primitive and standard types. */
        public operator fun invoke(value: Int): Literal = Literal(value.toString(), XSD.integer)
        public operator fun invoke(value: Long): Literal = Literal(value.toString(), XSD.integer)
        public operator fun invoke(value: Double): Literal = value.toLiteral()
        public operator fun invoke(value: Float): Literal = value.toLiteral()
        public operator fun invoke(value: Boolean): Literal = if (value) TrueLiteral else FalseLiteral
        public operator fun invoke(value: BigDecimal): Literal =
            Literal(com.geoknoesis.kastor.rdf.xsd.XsdDecimal.canonicalLexical(value), XSD.decimal)
        public operator fun invoke(value: BigInteger): Literal = Literal(value.toString(), XSD.integer)
        public operator fun invoke(value: LocalDate): Literal = value.toLiteral()
        public operator fun invoke(value: LocalTime): Literal = value.toLiteral()
        public operator fun invoke(value: LocalDateTime): Literal = value.toLiteral()

        // OffsetDateTime always carries a zone offset, so xsd:dateTimeStamp (which
        // mandates a timezone) is the precise type, consistent with Instant below.
        public operator fun invoke(value: OffsetDateTime): Literal =
            Literal(xsdYearFix(value.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)), XSD.dateTimeStamp)

        public operator fun invoke(value: Instant): Literal = value.toLiteral()
        public operator fun invoke(value: Year): Literal = value.toLiteral()
        public operator fun invoke(value: YearMonth): Literal = value.toLiteral()
        public operator fun invoke(value: ByteArray): Literal =
            Literal(Base64.getEncoder().encodeToString(value), XSD.base64Binary)

        /**
         * Creates a language-tagged string literal (`rdf:langString`).
         *
         * @param lexical The string content
         * @param lang The language tag (e.g., "en", "fr", "de")
         */
        public operator fun invoke(lexical: String, lang: String): Literal = LangString(lexical, lang)

        /**
         * Creates a directional language-tagged string literal (RDF 1.2, `rdf:dirLangString`).
         *
         * Equivalent to `LangString(lexical, lang, direction)`. Serialises as
         * `"text"@lang--ltr` or `"text"@lang--rtl`.
         */
        public operator fun invoke(lexical: String, lang: String, direction: Direction): Literal =
            LangString(lexical, lang, direction)
    }
}

/**
 * Base text direction for an RDF 1.2 directional language string (`rdf:dirLangString`).
 *
 * The Turtle 1.2 lexical form for a directional literal is
 * `"text"@lang--ltr` or `"text"@lang--rtl`.
 */
public enum class Direction(public val token: String) {
    LTR("ltr"),
    RTL("rtl");

    public companion object {
        /** Parse a direction token (`"ltr"` / `"rtl"`, case-insensitive). Returns null on miss. */
        public fun fromToken(token: String?): Direction? = when (token?.lowercase()) {
            null, "" -> null
            "ltr" -> LTR
            "rtl" -> RTL
            else -> null
        }
    }
}

/**
 * Represents a language-tagged string literal in RDF.
 *
 * When [direction] is null the datatype is `rdf:langString`. When [direction] is set,
 * the datatype is `rdf:dirLangString` (RDF 1.2) and the literal serialises as
 * `"text"@lang--ltr` / `--rtl`.
 *
 * Language tags must match the Turtle/SPARQL `LANGTAG` grammar
 * (`[a-zA-Z]+ ('-' [a-zA-Z0-9]+)*`) with subtags of at most 8 characters (BCP 47). The tag is kept exactly as
 * given - `LangString("x", "en-GB").lang` is `"en-GB"` - and serialised that way. Because RDF
 * compares language tags case-insensitively, [equals] and [hashCode] use [normalizedLang], so
 * `LangString("x", "en-GB") == LangString("x", "en-gb")`. The lexical form and the direction
 * are still compared exactly.
 *
 * @property lexical The string content of the literal
 * @property lang The language tag exactly as given (e.g., "en", "en-US")
 * @property normalizedLang The language tag in lower case, as used for comparison (e.g., "en-us")
 * @property direction Optional base direction (RDF 1.2). null means plain `rdf:langString`.
 * @throws IllegalArgumentException if [lang] is not a well-formed language tag
 */
public class LangString(
    public override val lexical: String,
    lang: String,
    public val direction: Direction? = null,
) : Literal {
    public val lang: String = lang.also {
        require(LiteralValidation.isWellFormedLanguageTag(it)) { "Invalid language tag: '$it'" }
    }

    public val normalizedLang: String = lang.lowercase(java.util.Locale.ROOT)

    public override val datatype: Iri
        get() = if (direction == null) RDF.langString else RDF.dirLangString

    public operator fun component1(): String = lexical
    public operator fun component2(): String = lang
    public operator fun component3(): Direction? = direction

    public fun copy(
        lexical: String = this.lexical,
        lang: String = this.lang,
        direction: Direction? = this.direction
    ): LangString = LangString(lexical, lang, direction)

    public override fun equals(other: Any?): Boolean =
        other is LangString && lexical == other.lexical && normalizedLang == other.normalizedLang && direction == other.direction

    public override fun hashCode(): Int =
        (lexical.hashCode() * 31 + normalizedLang.hashCode()) * 31 + (direction?.hashCode() ?: 0)

    public override fun toString(): String = when (direction) {
        null -> "\"${escapeLiteralLexical(lexical)}\"@$lang"
        else -> "\"${escapeLiteralLexical(lexical)}\"@$lang--${direction.token}"
    }
}

/**
 * Validates a language tag against the Turtle/SPARQL `LANGTAG` grammar
 * (`[a-zA-Z]+ ('-' [a-zA-Z0-9]+)*`) and returns it in lower case, the form RDF uses to compare tags.
 *
 * @throws IllegalArgumentException if the tag is empty or malformed
 */
public fun normalizeLanguageTag(tag: String): String {
    require(LiteralValidation.isWellFormedLanguageTag(tag)) { "Invalid language tag: '$tag'" }
    return tag.lowercase(java.util.Locale.ROOT)
}

/** Escapes a lexical form for use inside a double-quoted N-Triples/Turtle/SPARQL string. */
internal fun escapeLiteralLexical(value: String): String {
    if (value.none { it == '"' || it == '\\' || it == '\n' || it == '\r' || it == '\t' || it == '\b' || it == '\u000C' }) {
        return value
    }
    return buildString(value.length + 8) {
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> append(c)
            }
        }
    }
}

/**
 * Represents a datatyped literal in RDF.
 *
 * @property lexical The string representation of the value
 * @property datatype The IRI identifying the data type; not `rdf:langString` or `rdf:dirLangString`, which need a
 *   language tag (see [LangString])
 * @throws IllegalArgumentException for the datatypes `rdf:langString` and `rdf:dirLangString`
 * @see [Literal]
 */
public data class TypedLiteral(
    public override val lexical: String,
    public override val datatype: Iri
) : Literal {
    init {
        // rdf:langString and rdf:dirLangString are the datatypes of language-tagged strings: a literal of such a
        // datatype without a language tag is not an RDF term. (Other ill-typed literals are legal RDF.)
        LiteralValidation.problem(datatype.value, null, false)?.let { problem ->
            throw IllegalArgumentException("$problem; use LangString(lexical, lang) or Literal(lexical, lang)")
        }
    }

    // Equal to TrueLiteral/FalseLiteral for "true"/"false"^^xsd:boolean, so equality does not depend on
    // which constructor produced the term.
    public override fun equals(other: Any?): Boolean = datatypedLiteralEquals(this, other)
    public override fun hashCode(): Int = datatypedLiteralHash(lexical, datatype)
    public override fun toString(): String = "\"${escapeLiteralLexical(lexical)}\"^^${datatype}"
}

private fun datatypedLiteralEquals(self: Literal, other: Any?): Boolean =
    other is Literal && other !is LangString && self.lexical == other.lexical && self.datatype == other.datatype

private fun datatypedLiteralHash(lexical: String, datatype: Iri): Int = lexical.hashCode() * 31 + datatype.hashCode()

/**
 * Interprets an `xsd:boolean` literal's value: `"true"`/`"1"` -> true, `"false"`/`"0"` -> false.
 * Returns null for other datatypes and for ill-typed lexical forms.
 */
public fun Literal.booleanValue(): Boolean? {
    if (datatype != XSD.boolean) return null
    return when (lexical) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}

/**
 * Represents the boolean literal `true` (`"true"^^xsd:boolean`).
 */
public object TrueLiteral : Literal {
    public override val lexical: String = "true"
    public override val datatype: Iri = XSD.boolean
    public override fun equals(other: Any?): Boolean = datatypedLiteralEquals(this, other)
    public override fun hashCode(): Int = datatypedLiteralHash(lexical, datatype)
    public override fun toString(): String = "\"true\"^^${XSD.boolean}"
}

/**
 * Represents the boolean literal `false` (`"false"^^xsd:boolean`).
 */
public object FalseLiteral : Literal {
    public override val lexical: String = "false"
    public override val datatype: Iri = XSD.boolean
    public override fun equals(other: Any?): Boolean = datatypedLiteralEquals(this, other)
    public override fun hashCode(): Int = datatypedLiteralHash(lexical, datatype)
    public override fun toString(): String = "\"false\"^^${XSD.boolean}"
}
