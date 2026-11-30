// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.dsl

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.SHACL

/**
 * A SHACL property path ([SHACL §2.3.1](https://www.w3.org/TR/shacl/#property-paths)), the value of `sh:path`.
 *
 * Build paths with the functions of [ShaclPathScope], which are in scope inside `nodeShape { }` and
 * `propertyShape { }` blocks, or with the constructors of the subclasses:
 *
 * ```kotlin
 * nodeShape("http://example.org/PersonShape") {
 *     property(inverse(EX.child)) { minCount = 1 }                       // ^ex:child
 *     property(sequence(EX.parent, EX.name)) { minCount = 1 }            // ex:parent / ex:name
 *     property(alternative(EX.phone, EX.email)) { minCount = 1 }         // ex:phone | ex:email
 *     property(zeroOrMore(RDFS.subClassOf)) { hasValue(EX.Agent) }       // rdfs:subClassOf*
 *     property(sequence(oneOrMore(EX.parent), predicate(EX.name))) { }   // ex:parent+ / ex:name
 * }
 * ```
 */
public sealed class ShaclPropertyPath {
    /** A predicate path: one IRI. */
    public data class Predicate(public val iri: Iri) : ShaclPropertyPath()

    /** `[ sh:inversePath path ]`: traverses [path] backwards. */
    public data class Inverse(public val path: ShaclPropertyPath) : ShaclPropertyPath()

    /** A sequence path: an RDF list of at least two paths, traversed one after the other. */
    public data class Sequence(public val steps: List<ShaclPropertyPath>) : ShaclPropertyPath() {
        init {
            require(steps.size >= 2) { "A SHACL sequence path needs at least two members, got ${steps.size}" }
        }
    }

    /** `[ sh:alternativePath ( … ) ]`: any of at least two paths. */
    public data class Alternative(public val options: List<ShaclPropertyPath>) : ShaclPropertyPath() {
        init {
            require(options.size >= 2) { "A SHACL alternative path needs at least two members, got ${options.size}" }
        }
    }

    /** `[ sh:zeroOrMorePath path ]`. */
    public data class ZeroOrMore(public val path: ShaclPropertyPath) : ShaclPropertyPath()

    /** `[ sh:oneOrMorePath path ]`. */
    public data class OneOrMore(public val path: ShaclPropertyPath) : ShaclPropertyPath()

    /** `[ sh:zeroOrOnePath path ]`. */
    public data class ZeroOrOne(public val path: ShaclPropertyPath) : ShaclPropertyPath()
}

/**
 * Builders for [ShaclPropertyPath], available inside [NodeShapeDsl] and [PropertyShapeDsl] blocks. Each builder
 * takes IRIs (predicate paths) or paths; wrap an IRI with [predicate] to mix both in one call.
 */
public interface ShaclPathScope {
    /** The predicate path of [iri] (to combine an IRI with other paths in [sequence] / [alternative]). */
    public fun predicate(iri: Iri): ShaclPropertyPath = ShaclPropertyPath.Predicate(iri)

    /** `^path` */
    public fun inverse(path: ShaclPropertyPath): ShaclPropertyPath = ShaclPropertyPath.Inverse(path)

    /** `^predicate` */
    public fun inverse(iri: Iri): ShaclPropertyPath = inverse(predicate(iri))

    /** `first / second / …` */
    public fun sequence(first: ShaclPropertyPath, second: ShaclPropertyPath, vararg rest: ShaclPropertyPath): ShaclPropertyPath =
        ShaclPropertyPath.Sequence(listOf(first, second) + rest)

    /** `first / second` over predicates. */
    public fun sequence(first: Iri, second: Iri): ShaclPropertyPath = sequence(predicate(first), predicate(second))

    /** `first / second / third` over predicates (wrap IRIs with [predicate] for longer sequences). */
    public fun sequence(first: Iri, second: Iri, third: Iri): ShaclPropertyPath =
        sequence(predicate(first), predicate(second), predicate(third))

    /** `first | second | …` */
    public fun alternative(first: ShaclPropertyPath, second: ShaclPropertyPath, vararg rest: ShaclPropertyPath): ShaclPropertyPath =
        ShaclPropertyPath.Alternative(listOf(first, second) + rest)

    /** `first | second` over predicates. */
    public fun alternative(first: Iri, second: Iri): ShaclPropertyPath = alternative(predicate(first), predicate(second))

    /** `first | second | third` over predicates (wrap IRIs with [predicate] for more alternatives). */
    public fun alternative(first: Iri, second: Iri, third: Iri): ShaclPropertyPath =
        alternative(predicate(first), predicate(second), predicate(third))

    /** `path*` */
    public fun zeroOrMore(path: ShaclPropertyPath): ShaclPropertyPath = ShaclPropertyPath.ZeroOrMore(path)

    /** `predicate*` */
    public fun zeroOrMore(iri: Iri): ShaclPropertyPath = zeroOrMore(predicate(iri))

    /** `path+` */
    public fun oneOrMore(path: ShaclPropertyPath): ShaclPropertyPath = ShaclPropertyPath.OneOrMore(path)

    /** `predicate+` */
    public fun oneOrMore(iri: Iri): ShaclPropertyPath = oneOrMore(predicate(iri))

    /** `path?` */
    public fun zeroOrOne(path: ShaclPropertyPath): ShaclPropertyPath = ShaclPropertyPath.ZeroOrOne(path)

    /** `predicate?` */
    public fun zeroOrOne(iri: Iri): ShaclPropertyPath = zeroOrOne(predicate(iri))
}

/**
 * Serializes [path] to the standard SHACL path RDF and returns the `sh:path` value. The triples describing a complex
 * path (blank nodes, RDF lists) are appended to [triples]; a predicate path needs none. A path object used several
 * times in [path] is written once and its node shared ([written], by identity), so a path built by reusing a
 * sub-path object is written in size linear in the number of objects, not of its unfolding.
 */
internal fun shaclPathToRdf(
    path: ShaclPropertyPath,
    nextBnode: (String) -> BlankNode,
    triples: MutableList<RdfTriple>,
    written: java.util.IdentityHashMap<ShaclPropertyPath, RdfTerm> = java.util.IdentityHashMap(),
): RdfTerm {
    written[path]?.let { return it }
    fun list(members: List<ShaclPropertyPath>): RdfTerm {
        // Members first, so that nested structures are numbered before the list cells that refer to them.
        val terms = members.map { shaclPathToRdf(it, nextBnode, triples, written) }
        val cells = terms.map { nextBnode("path") }
        terms.forEachIndexed { i, term ->
            triples += RdfTriple(cells[i], RDF.first, term)
            triples += RdfTriple(cells[i], RDF.rest, cells.getOrNull(i + 1) ?: RDF.nil)
        }
        return cells.first()
    }
    fun unary(property: Iri, child: ShaclPropertyPath): RdfTerm {
        val value = shaclPathToRdf(child, nextBnode, triples, written)
        return nextBnode("path").also { triples += RdfTriple(it, property, value) }
    }
    val term = when (path) {
        is ShaclPropertyPath.Predicate -> path.iri
        is ShaclPropertyPath.Inverse -> unary(SHACL.inversePath, path.path)
        is ShaclPropertyPath.Sequence -> list(path.steps)
        is ShaclPropertyPath.Alternative -> {
            val head = list(path.options)
            nextBnode("path").also { triples += RdfTriple(it, SHACL.alternativePath, head) }
        }
        is ShaclPropertyPath.ZeroOrMore -> unary(SHACL.zeroOrMorePath, path.path)
        is ShaclPropertyPath.OneOrMore -> unary(SHACL.oneOrMorePath, path.path)
        is ShaclPropertyPath.ZeroOrOne -> unary(SHACL.zeroOrOnePath, path.path)
    }
    written[path] = term
    return term
}
