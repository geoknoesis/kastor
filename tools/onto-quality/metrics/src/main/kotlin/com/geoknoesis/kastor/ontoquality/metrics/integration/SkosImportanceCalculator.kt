// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics.integration

import com.geoknoesis.kastor.ontoquality.metrics.ImportanceWeights
import com.geoknoesis.kastor.ontoquality.metrics.MetricsConfig
import com.geoknoesis.kastor.ontoquality.metrics.compute.CycleDetector
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.SKOS
import kotlin.math.ln

/**
 * Computes per-concept structural importance in `[0.0, 1.0]` for SKOS vocabularies that declare no OWL classes
 * (so `--with-metrics` prioritizes structurally central SKOS concepts by narrower descendants, associative
 * `skos:related` degree, hierarchy depth, and label presence).
 */
internal fun computeSkosImportance(
    ontology: RdfGraph,
    weights: ImportanceWeights,
    excludedNamespaces: Set<String> = MetricsConfig.DEFAULT_EXCLUDED_NAMESPACES,
): ImportanceComputation {
    val concepts = LinkedHashSet<String>()
    val children = HashMap<String, MutableSet<String>>()
    val parents = HashMap<String, MutableSet<String>>()
    val relatedCount = HashMap<String, Int>()
    val labelled = HashSet<String>()

    fun excluded(iri: String): Boolean = excludedNamespaces.any { iri.startsWith(it) }

    val broaderLinks = ArrayList<Pair<String, String>>()
    val relatedLinks = ArrayList<Pair<String, String>>()

    for (t in ontology.getTriplesSequence()) {
        val subj = (t.subject as? Iri)?.value
        val obj = (t.obj as? Iri)?.value
        when (t.predicate) {
            RDF.type -> if (subj != null && obj == SKOS.Concept.value && !excluded(subj)) concepts.add(subj)
            SKOS.broader -> if (subj != null && obj != null) broaderLinks.add(subj to obj)
            SKOS.narrower -> if (subj != null && obj != null) broaderLinks.add(obj to subj)
            SKOS.related -> if (subj != null && obj != null) relatedLinks.add(subj to obj)
            SKOS.prefLabel, RDFS.label -> if (subj != null) labelled.add(subj)
            else -> Unit
        }
    }
    if (concepts.isEmpty()) return ImportanceComputation(emptyMap(), emptyMap())

    for ((child, parent) in broaderLinks) {
        if (child in concepts && parent in concepts && child != parent) {
            children.getOrPut(parent) { LinkedHashSet() }.add(child)
            parents.getOrPut(child) { LinkedHashSet() }.add(parent)
        }
    }
    for ((a, b) in relatedLinks) {
        if (a in concepts && b in concepts && a != b) {
            relatedCount[a] = (relatedCount[a] ?: 0) + 1
            relatedCount[b] = (relatedCount[b] ?: 0) + 1
        }
    }

    val parentSets = parents.mapValues { it.value.toSet() }
    val childSets = children.mapValues { it.value.toSet() }
    val cycleParticipants = CycleDetector.cycleParticipants(concepts, parentSets)
    val depthBy = computeSkosDepths(concepts, parentSets, childSets, cycleParticipants)
    val descendantStats = DescendantCountStats()
    val descendantCounts = countTransitiveDescendants(concepts, childSets, stats = descendantStats)

    val fanOutSignal = concepts.associateWith { ln(1.0 + descendantCounts.getValue(it).toDouble()) }
    val incomingSignal = concepts.associateWith { ln(1.0 + (relatedCount[it] ?: 0).toDouble()) }
    val shallowSignal =
        concepts.associateWith { c ->
            if (c in cycleParticipants) CYCLE_PARTICIPANT_SHALLOW_SIGNAL else 1.0 / maxOf(1, depthBy[c] ?: 1)
        }
    val labelSignal = concepts.associateWith { if (it in labelled) 1.0 else 0.0 }

    fun norm(m: Map<String, Double>): Map<String, Double> {
        val mx = m.values.maxOrNull() ?: 0.0
        if (mx <= 0.0) return concepts.associateWith { 0.0 }
        return m.mapValues { (_, v) -> (v / mx).coerceIn(0.0, 1.0) }
    }

    val nFan = norm(fanOutSignal)
    val nIn = norm(incomingSignal)
    val nSh = norm(shallowSignal)

    val importance =
        concepts.associateWith { c ->
            weights.fanOutWeight * nFan.getValue(c) +
                weights.incomingPropertiesWeight * nIn.getValue(c) +
                weights.shallowDepthWeight * nSh.getValue(c) +
                weights.labelPresenceWeight * labelSignal.getValue(c)
        }

    val hints =
        concepts.associateWith { c ->
            val dc = childSets[c]?.size ?: 0
            val td = descendantCounts.getValue(c)
            val rel = relatedCount[c] ?: 0
            val parts = mutableListOf<String>()
            when {
                td == 0 -> parts.add("no narrower concepts in asserted hierarchy")
                td == dc -> parts.add("$dc direct narrower concepts")
                c in descendantStats.estimatedClasses -> parts.add("$dc direct narrower concepts; about $td transitive descendants")
                else -> parts.add("$dc direct narrower concepts; $td transitive descendants")
            }
            if (rel > 0) parts.add("linked by $rel skos:related edge(s)")
            parts.joinToString("; ")
        }

    return ImportanceComputation(importance = importance, hints = hints)
}

private fun computeSkosDepths(
    concepts: Set<String>,
    parents: Map<String, Set<String>>,
    children: Map<String, Set<String>>,
    cycleParticipants: Set<String>,
): Map<String, Int> {
    fun acyclic(c: String) = c in concepts && c !in cycleParticipants
    val remaining = HashMap<String, Int>()
    val queue = ArrayDeque<String>()
    val depth = HashMap<String, Int>()
    for (c in concepts) {
        if (!acyclic(c)) continue
        val pCount = parents[c].orEmpty().count { acyclic(it) }
        remaining[c] = pCount
        if (pCount == 0) {
            queue.addLast(c)
            depth[c] = 1
        }
    }
    while (queue.isNotEmpty()) {
        val c = queue.removeFirst()
        val d = depth.getValue(c)
        for (ch in children[c].orEmpty()) {
            if (!acyclic(ch)) continue
            depth[ch] = maxOf(depth[ch] ?: 0, d + 1)
            val left = remaining.getValue(ch) - 1
            remaining[ch] = left
            if (left == 0) queue.addLast(ch)
        }
    }
    return depth
}
