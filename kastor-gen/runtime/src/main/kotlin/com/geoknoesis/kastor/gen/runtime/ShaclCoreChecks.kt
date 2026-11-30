// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.xsd.XsdNumbers
import com.geoknoesis.kastor.rdf.xsd.XsdNumeric
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.OffsetTime
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Runtime evaluation helpers for SHACL Core constraints used by generated embedded validators:
 * `sh:uniqueLang`, `sh:languageIn`, `sh:closed` / `sh:ignoredProperties`, property-pair comparisons
 * (`sh:equals`, `sh:disjoint`, `sh:lessThan`, `sh:lessThanOrEquals`), and cycle-safe recursive shape checks.
 */
public object ShaclCoreChecks {

    private const val XSD = "http://www.w3.org/2001/XMLSchema#"
    private const val XSD_STRING = "${XSD}string"
    private const val XSD_BOOLEAN = "${XSD}boolean"
    private const val XSD_DATE = "${XSD}date"
    private const val XSD_DATE_TIME = "${XSD}dateTime"
    private const val XSD_DATE_TIME_STAMP = "${XSD}dateTimeStamp"
    private const val XSD_TIME = "${XSD}time"

    private val activeChecks = ThreadLocal<MutableSet<Pair<String, RdfTerm>>?>()

    /**
     * SHACL 4.4.4 (`sh:uniqueLang`): returns the normalized language tags that appear more than once among
     * language-tagged literals in [values], in sorted deterministic order. Non-language-tagged values are ignored.
     */
    @JvmStatic
    public fun duplicateLangTags(values: List<RdfTerm>): List<String> {
        val seen = HashSet<String>()
        val duplicates = LinkedHashSet<String>()
        values.forEach { term ->
            if (term is LangString && !seen.add(term.normalizedLang)) {
                duplicates.add(term.normalizedLang)
            }
        }
        return duplicates.sorted()
    }

    /**
     * SHACL 4.4.3 (`sh:languageIn`): returns true iff [term] is a [LangString] whose language tag matches at least
     * one tag in [allowedTags] under BCP 47 basic filtering (SPARQL `langMatches`).
     */
    @JvmStatic
    public fun matchesLanguageIn(term: RdfTerm, allowedTags: Collection<String>): Boolean {
        val langString = term as? LangString ?: return false
        val tag = langString.normalizedLang
        return allowedTags.any { raw ->
            val range = raw.lowercase(Locale.ROOT)
            range == "*" || tag == range || tag.startsWith("$range-")
        }
    }

    /**
     * SHACL 4.8.1 (`sh:closed` / `sh:ignoredProperties`): returns every `(predicate, object)` pair of [focus] in
     * [graph] whose predicate is not in [allowedPredicates], sorted deterministically.
     */
    @JvmStatic
    public fun closedViolations(
        graph: RdfGraph,
        focus: RdfTerm,
        allowedPredicates: Set<Iri>,
    ): List<Pair<Iri, RdfTerm>> {
        val resource = focus as? RdfResource ?: return emptyList()
        return graph.find(resource)
            .filter { it.predicate !in allowedPredicates }
            .map { it.predicate to it.obj }
            .sortedWith(compareBy({ it.first.value }, { it.second.toString() }))
    }

    /**
     * SHACL 4.5.1 (`sh:equals`): returns every value present in [values] but missing from [otherValues],
     * followed by every value present in [otherValues] but missing from [values].
     */
    @JvmStatic
    public fun equalsViolations(values: List<RdfTerm>, otherValues: List<RdfTerm>): List<RdfTerm> {
        val left = values.toSet()
        val right = otherValues.toSet()
        return values.filter { it !in right } + otherValues.filter { it !in left }
    }

    /**
     * SHACL 4.5.2 (`sh:disjoint`): returns every value in [values] that also appears in [otherValues].
     */
    @JvmStatic
    public fun disjointViolations(values: List<RdfTerm>, otherValues: List<RdfTerm>): List<RdfTerm> {
        val right = otherValues.toSet()
        return values.filter { it in right }
    }

    /**
     * SHACL 4.5.3 (`sh:lessThan`) and 4.5.4 (`sh:lessThanOrEquals`): returns each value in [values] that fails
     * comparison against a value in [otherValues] (including incomparable pairs).
     */
    @JvmStatic
    public fun lessThanViolations(
        values: List<RdfTerm>,
        otherValues: List<RdfTerm>,
        orEquals: Boolean,
    ): List<RdfTerm> {
        val violating = mutableListOf<RdfTerm>()
        for (left in values) {
            for (right in otherValues) {
                val cmp = compareTerms(left, right)
                val failed = if (orEquals) cmp == null || cmp > 0 else cmp == null || cmp >= 0
                if (failed) violating += left
            }
        }
        return violating
    }

    /**
     * Compares two RDF terms per SHACL/SPARQL ordering rules. Returns `null` when the terms are incomparable.
     */
    @JvmStatic
    public fun compareTerms(left: RdfTerm, right: RdfTerm): Int? {
        val a = left as? Literal ?: return null
        val b = right as? Literal ?: return null
        if (a is LangString || b is LangString) return null

        val numA = XsdNumeric.parse(a.datatype.value, XsdNumbers.trimXmlWhitespace(a.lexical))
        val numB = XsdNumeric.parse(b.datatype.value, XsdNumbers.trimXmlWhitespace(b.lexical))
        if (numA != null && numB != null) return XsdNumeric.compare(numA, numB)

        val dtA = a.datatype.value
        val dtB = b.datatype.value
        return when {
            dtA == XSD_STRING && dtB == XSD_STRING -> a.lexical.compareTo(b.lexical)
            dtA == XSD_BOOLEAN && dtB == XSD_BOOLEAN -> {
                val ba = XsdLiterals.boolean(a) ?: return null
                val bb = XsdLiterals.boolean(b) ?: return null
                ba.compareTo(bb)
            }
            dtA == XSD_DATE && dtB == XSD_DATE -> {
                val da = XsdLiterals.localDate(a) ?: return null
                val db = XsdLiterals.localDate(b) ?: return null
                da.compareTo(db)
            }
            isDateTime(dtA) && isDateTime(dtB) -> compareDateTimes(a, b)
            dtA == XSD_TIME && dtB == XSD_TIME -> compareTimes(a, b)
            else -> null
        }
    }

    /**
     * Guards recursive shape conformance checks (`sh:node`, `sh:qualifiedValueShape`, logical operators) against
     * infinite recursion on cyclic graphs or recursive SHACL shapes. Re-entering `(shapeKey, node)` assumes
     * conformance (coinductive greatest fixpoint).
     */
    @JvmStatic
    public fun withCycleGuard(shapeKey: String, node: RdfTerm, evaluate: () -> Boolean): Boolean {
        val existing = activeChecks.get()
        val active = existing ?: HashSet<Pair<String, RdfTerm>>().also { activeChecks.set(it) }
        val key = shapeKey to node
        if (!active.add(key)) return true
        return try {
            evaluate()
        } finally {
            active.remove(key)
            if (existing == null && active.isEmpty()) activeChecks.remove()
        }
    }

    private fun isDateTime(datatype: String): Boolean =
        datatype == XSD_DATE_TIME || datatype == XSD_DATE_TIME_STAMP

    private fun compareDateTimes(a: Literal, b: Literal): Int? {
        if (!XsdLiterals.isWellFormed(a) || !XsdLiterals.isWellFormed(b)) return null
        val lexA = XsdNumbers.trimXmlWhitespace(a.lexical)
        val lexB = XsdNumbers.trimXmlWhitespace(b.lexical)
        val offA = parseOffsetDateTime(lexA)
        val offB = parseOffsetDateTime(lexB)
        if (offA != null && offB != null) return offA.toInstant().compareTo(offB.toInstant())
        if (offA != null || offB != null) return null
        val locA = parseLocalDateTime(lexA) ?: return null
        val locB = parseLocalDateTime(lexB) ?: return null
        return locA.compareTo(locB)
    }

    private fun compareTimes(a: Literal, b: Literal): Int? {
        if (!XsdLiterals.isWellFormed(a) || !XsdLiterals.isWellFormed(b)) return null
        val lexA = XsdNumbers.trimXmlWhitespace(a.lexical)
        val lexB = XsdNumbers.trimXmlWhitespace(b.lexical)
        val offA = parseOffsetTime(lexA)
        val offB = parseOffsetTime(lexB)
        if (offA != null && offB != null) return offA.compareTo(offB)
        if (offA != null || offB != null) return null
        val locA = parseLocalTime(lexA) ?: return null
        val locB = parseLocalTime(lexB) ?: return null
        return locA.compareTo(locB)
    }

    private fun parseOffsetDateTime(text: String): OffsetDateTime? = try {
        OffsetDateTime.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }

    private fun parseLocalDateTime(text: String): LocalDateTime? = try {
        LocalDateTime.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }

    private fun parseOffsetTime(text: String): OffsetTime? = try {
        OffsetTime.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }

    private fun parseLocalTime(text: String): LocalTime? = try {
        LocalTime.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }
}
