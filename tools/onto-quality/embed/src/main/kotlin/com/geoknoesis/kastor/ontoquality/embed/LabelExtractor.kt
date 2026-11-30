// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.LiteralValidation
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.SKOS
import java.util.Locale

/**
 * Builds the text that is embedded for each entity.
 *
 * One entity is embedded in **one language**: the preferred language (the `language` argument; by default the
 * ontology's dominant label language, the tag carried by most label literals, ties going to the smallest tag) when
 * the entity has a label in it, else its untagged labels, else its labels in the smallest language tag. Language
 * tags are compared case-insensitively; `""` prefers untagged labels. Within that language the preferred labels (`rdfs:label`,
 * `skos:prefLabel`) are used, and `skos:altLabel` only when the entity has no preferred label in it. The literals
 * are de-duplicated and sorted, so the text does not depend on the serialisation order of the graph. Without this a
 * multilingual SKOS scheme embedded a polyglot string, and similarity followed shared translations, not meaning.
 *
 * Definitions (`skos:definition`, `rdfs:comment`) for label–definition drift follow the same language rule.
 */
public object LabelExtractor {
    /** Label predicates by preference: preferred labels first, alternative labels only as a fallback. */
    private val labelPredicates =
        mapOf(
            RDFS.label to 0,
            SKOS.prefLabel to 0,
            SKOS.altLabel to 1,
        )

    private val definitionPredicates =
        mapOf(
            SKOS.definition to 0,
            RDFS.comment to 0,
        )

    private val excludedPrefixes =
        listOf(
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
            "http://www.w3.org/2000/01/rdf-schema#",
            "http://www.w3.org/2002/07/owl#",
            "http://www.w3.org/2001/XMLSchema#",
            "http://www.w3.org/ns/shacl#",
            "http://www.w3.org/2004/02/skos/core#",
            "http://purl.org/dc/terms/",
        )

    /** One literal of an entity: its predicate's preference rank, its lower-case language tag ("" if none), its text. */
    private data class Text(val rank: Int, val language: String, val lexical: String)

    /**
     * One text per labelled entity, in one language (see the class documentation).
     *
     * @param language the preferred label language, for example `"fr"`; null (the default) uses the ontology's
     *   dominant label language.
     */
    @JvmOverloads
    public fun extractLabelTexts(
        graph: RdfGraph,
        separator: String = " ; ",
        language: String? = null,
    ): Map<RdfResource, String> {
        val labels = collectTexts(graph, labelPredicates)
        val preferred = preferredLanguage(language, labels.values)
        return labels.mapValues { (_, texts) -> select(texts, preferred, separator) }.filterValues { it.isNotBlank() }
    }

    /**
     * Label + definition strings for `owl:Class`, `rdfs:Class`, and `skos:Concept` resources (for label–definition
     * drift). The label is the one [extractLabelTexts] builds with the same [language]; the definition is taken in the
     * label's language when the resource has one there.
     */
    @JvmOverloads
    public fun extractLabelAndDefinitionTexts(
        graph: RdfGraph,
        separator: String = " ; ",
        language: String? = null,
    ): List<Pair<Iri, Pair<String, String>>> {
        val targets = driftTargetIris(graph)
        if (targets.isEmpty()) return emptyList()
        val allLabels = collectTexts(graph, labelPredicates)
        val preferred = preferredLanguage(language, allLabels.values)
        val labels = allLabels.filterKeys { it in targets }
        val definitions = collectTexts(graph, definitionPredicates).filterKeys { it in targets }

        val out = ArrayList<Pair<Iri, Pair<String, String>>>()
        for (iri in targets.sortedBy { it.value }) {
            val labelTexts = labels[iri] ?: continue
            val definitionTexts = definitions[iri] ?: continue
            val labelLanguage = chooseLanguage(labelTexts, preferred)
            val label = select(labelTexts, preferred, separator)
            val definition = select(definitionTexts, labelLanguage, separator)
            if (label.isBlank() || definition.isBlank()) continue
            out.add(iri to (label to definition))
        }
        return out
    }

    private val driftTargetTypes = setOf(OWL.Class, RDFS.Class, SKOS.Concept)

    private fun driftTargetIris(graph: RdfGraph): Set<Iri> {
        val out = HashSet<Iri>()
        for (t in graph.getTriplesSequence()) {
            if (t.predicate != RDF.type) continue
            if (t.obj !in driftTargetTypes) continue
            val subj = t.subject
            if (subj is Iri && includeResource(subj)) out.add(subj)
        }
        return out
    }

    private fun collectTexts(graph: RdfGraph, predicates: Map<Iri, Int>): Map<Iri, List<Text>> {
        val acc = HashMap<Iri, HashSet<Text>>()
        for (t in graph.getTriplesSequence()) {
            val rank = predicates[t.predicate] ?: continue
            val s = t.subject as? Iri ?: continue
            if (!includeResource(s)) continue
            val literal = t.obj as? Literal ?: continue
            val language = (literal as? LangString)?.normalizedLang.orEmpty()
            acc.getOrPut(s) { HashSet() }.add(Text(rank, language, literal.lexical))
        }
        return acc.mapValues { it.value.toList() }
    }

    /** [requested] in lower case, or the dominant language of [labels] when null. */
    private fun preferredLanguage(requested: String?, labels: Collection<List<Text>>): String =
        if (requested == null) dominantLanguage(labels) else normalizeLanguage(requested)

    /** [tag] in lower case; `""` (untagged) or a well-formed language tag, else [IllegalArgumentException]. */
    internal fun normalizeLanguage(tag: String): String {
        require(tag.isEmpty() || LiteralValidation.isWellFormedLanguageTag(tag)) { "Invalid label language tag: '$tag'" }
        return tag.lowercase(Locale.ROOT)
    }

    /** The language tag most label literals carry (ties: the smallest tag); "" when no label is language-tagged. */
    private fun dominantLanguage(texts: Collection<List<Text>>): String =
        texts.asSequence().flatten().filter { it.language.isNotEmpty() }
            .groupingBy { it.language }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()?.key.orEmpty()

    private fun chooseLanguage(texts: List<Text>, preferred: String): String =
        when {
            texts.any { it.language == preferred } -> preferred
            texts.any { it.language.isEmpty() } -> ""
            else -> texts.minOf { it.language }
        }

    /** The best-ranked literals of [texts] in the chosen language, de-duplicated, sorted and joined. */
    private fun select(texts: List<Text>, preferred: String, separator: String): String {
        val language = chooseLanguage(texts, preferred)
        val inLanguage = texts.filter { it.language == language }
        val best = inLanguage.minOf { it.rank }
        return inLanguage.filter { it.rank == best }.map { it.lexical }.distinct().sorted().joinToString(separator)
    }

    private fun includeResource(res: RdfResource): Boolean {
        if (res !is Iri) return false
        val s = res.value
        return excludedPrefixes.none { s.startsWith(it) }
    }
}
