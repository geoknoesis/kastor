// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.lang
import com.geoknoesis.kastor.rdf.string
import com.geoknoesis.kastor.rdf.vocab.SKOS

/**
 * Human-readable SKOS triple helpers inside [TripleDsl] or [GraphDsl] blocks.
 *
 * Example:
 * ```kotlin
 * repo.add {
 *   skos {
 *     city.broader(country)
 *     country.narrower(city)
 *     city.prefLabel("City", "en")
 *     city.inScheme(scheme)
 *   }
 * }
 * ```
 */
public fun TripleDsl.skos(block: SkosTripleBuilder.() -> Unit): Unit {
    SkosTripleBuilder(tripleSink).apply(block)
}

public fun GraphDsl.skos(block: SkosTripleBuilder.() -> Unit): Unit {
    SkosTripleBuilder(tripleSink).apply(block)
}

/**
 * Collects SKOS assertions using vocabulary-aligned names ([SKOS] IRIs).
 */
@RdfDslMarker
public class SkosTripleBuilder(private val out: MutableList<RdfTriple>) {

    // --- Semantic relations (concept ↔ concept) ---

    /** Narrower concept [SKOS.broader] wider concept. */
    public infix fun RdfResource.broader(wider: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.broader, wider))
    }

    /** Wider concept [SKOS.narrower] narrower concept. */
    public infix fun RdfResource.narrower(narrower: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.narrower, narrower))
    }

    /** [SKOS.related] associative concept link. */
    public infix fun RdfResource.related(other: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.related, other))
    }

    public infix fun RdfResource.broaderTransitive(wider: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.broaderTransitive, wider))
    }

    public infix fun RdfResource.narrowerTransitive(narrower: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.narrowerTransitive, narrower))
    }

    // --- Mapping properties ---

    public infix fun RdfResource.broaderMatch(wider: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.broaderMatch, wider))
    }

    public infix fun RdfResource.narrowerMatch(narrower: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.narrowerMatch, narrower))
    }

    public infix fun RdfResource.relatedMatch(other: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.relatedMatch, other))
    }

    public infix fun RdfResource.exactMatch(other: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.exactMatch, other))
    }

    public infix fun RdfResource.closeMatch(other: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.closeMatch, other))
    }

    // --- Schemes & collections ---

    /** Concept [SKOS.inScheme] scheme. */
    public infix fun RdfResource.inScheme(scheme: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.inScheme, scheme))
    }

    /** [SKOS.hasTopConcept] from scheme to top concept. */
    public infix fun RdfResource.hasTopConcept(concept: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.hasTopConcept, concept))
    }

    /** Concept [SKOS.topConceptOf] scheme. */
    public infix fun RdfResource.topConceptOf(scheme: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.topConceptOf, scheme))
    }

    /** Ordered/unordered [SKOS.member] from collection to member resource. */
    public infix fun RdfResource.member(element: RdfResource): Unit {
        out.add(RdfTriple(this, SKOS.member, element))
    }

    // --- Lexical / documentation (literals) ---

    public fun RdfResource.prefLabel(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.prefLabel, literalFor(text, lang)))
    }

    public fun RdfResource.altLabel(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.altLabel, literalFor(text, lang)))
    }

    public fun RdfResource.hiddenLabel(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.hiddenLabel, literalFor(text, lang)))
    }

    public fun RdfResource.notation(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.notation, literalFor(text, lang)))
    }

    public fun RdfResource.definition(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.definition, literalFor(text, lang)))
    }

    public fun RdfResource.scopeNote(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.scopeNote, literalFor(text, lang)))
    }

    public fun RdfResource.example(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.example, literalFor(text, lang)))
    }

    public fun RdfResource.note(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.note, literalFor(text, lang)))
    }

    public fun RdfResource.changeNote(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.changeNote, literalFor(text, lang)))
    }

    public fun RdfResource.editorialNote(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.editorialNote, literalFor(text, lang)))
    }

    public fun RdfResource.historyNote(text: String, lang: String? = null): Unit {
        out.add(RdfTriple(this, SKOS.historyNote, literalFor(text, lang)))
    }

    /** Plain literal or language-tagged literal when [lang] is non-null. */
    private fun literalFor(text: String, lang: String?): RdfTerm =
        if (lang != null) lang(text, lang) else string(text)
}
