// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.vocab.RDF
import java.security.MessageDigest

/**
 * Parse-independent keys for blank nodes, used by [FindingRef] so findings on blank nodes (e.g. `owl:Restriction`)
 * keep their ref when the same file is parsed again (parser labels change on every parse).
 *
 * A key combines:
 * - the node's **own structure** (triples with IRIs/literals and recursively nested blank nodes up to [DEPTH_ROUNDS]);
 * - its **owner chain** (predicates leading from IRIs or root blank nodes);
 * - flat **RDF lists** described at their head so sibling edits do not re-key other members.
 *
 * Work is bounded by the requested findings and their IRI context (at most [MAX_SIBLINGS] blank-node objects per
 * IRI/predicate; full-graph indexing triggers after [MAX_LOOKUPS] `find` calls). Duplicate keys are numbered `-2`,
 * `-3`, ... in canonical order via [BlankNodeDuplicateOrder] (colour refinement, canonical labelling up to
 * [MAX_CANON_NODES]/[MAX_CANON_WORK], component signatures, and BFS profiles up to [MAX_PROFILE_WORK]).
 */
internal object BlankNodeKeys {
    /** Most steps followed through blank nodes, down the structure of a node and up its owner chain. */
    const val DEPTH_ROUNDS: Int = 64

    /** Most blank-node objects of one IRI and predicate that are searched for duplicates of a requested node. */
    const val MAX_SIBLINGS: Int = 10_000

    /** Largest component that is labelled canonically to order duplicates inside it. */
    const val MAX_CANON_NODES: Int = 512

    /** Largest group of tied nodes for which the node to single out is chosen by looking ahead. */
    const val MAX_CANON_CHOICES: Int = 16

    /** Node visits available to canonical labelling per call; beyond it the remaining ties keep graph order. */
    const val MAX_CANON_WORK: Long = 2_000_000

    /** Node and link visits available per call to describe the surroundings of tied nodes. */
    const val MAX_PROFILE_WORK: Long = 4_000_000

    /** [RdfGraph.find] calls after which the graph is read once in full and indexed. */
    const val MAX_LOOKUPS: Int = 256

    private const val MAX_TRIPLE_TERM_DEPTH: Int = 64

    /** Work done by one [compute] call, for tests. */
    class Stats {
        /** Blank nodes whose triples were read. */
        var describedNodes: Int = 0

        /** Calls of [RdfGraph.find]. */
        var lookups: Int = 0

        /** Full reads of the graph ([RdfGraph.getTriplesSequence]): 0, or 1 once [lookups] reached the limit. */
        var fullReads: Int = 0
    }

    /**
     * Keys for the [nodes] that occur in [graph] (others are left out).
     *
     * @param prefix start of every key; callers keying nodes of two graphs use two prefixes.
     * @param maxLookups [RdfGraph.find] calls after which the graph is read once in full ([MAX_LOOKUPS]).
     */
    fun compute(
        graph: RdfGraph,
        nodes: Set<BlankNode>,
        prefix: String = "_:k",
        stats: Stats? = null,
        maxLookups: Int = MAX_LOOKUPS,
    ): Map<BlankNode, String> {
        if (nodes.isEmpty()) return emptyMap()
        return Keying(graph, stats ?: Stats(), maxLookups).keys(nodes, prefix)
    }

    private class Keying(private val graph: RdfGraph, private val stats: Stats, private val maxLookups: Int) {
        private var scan: BlankNodeScan? = null
        private var lookups = 0
        private val nodes = ArrayList<BlankNodeGraphNode>()
        private val byTerm = HashMap<BlankNode, BlankNodeGraphNode>()
        private val queue = ArrayDeque<BlankNodeGraphNode>()
        private var components = 0

        /** Root edges of the requested components, where their duplicates are searched. */
        private val contextEdges = LinkedHashSet<BlankNodeRootEdge>()

        /** Smallest root edge of every component. */
        private val firstRootEdge = ArrayList<BlankNodeRootEdge?>()

        private val digest = MessageDigest.getInstance("SHA-256")
        private val textBuffer = ByteArray(2048)
        private val predicateIds = HashMap<String, Long>()
        private val inner = ArrayList<BlankNode>()
        private var outHi = 0L
        private var outLo = 0L

        private val firstLabel = label(BlankNodeHash.DOWN, RDF.first)
        private val restLabel = label(BlankNodeHash.DOWN, RDF.rest)

        /** `rdf:reifies` triples by the blank nodes inside their triple term. */
        private val reified: Map<BlankNode, List<RdfTriple>> by lazy(LazyThreadSafetyMode.NONE) {
            val map = HashMap<BlankNode, MutableList<RdfTriple>>()
            for (t in reifiesTriples()) {
                val term = t.obj as? TripleTerm ?: continue
                val found = LinkedHashSet<BlankNode>()
                collectBlankNodes(term, found, 0)
                for (b in found) map.getOrPut(b) { ArrayList(1) }.add(t)
            }
            map
        }

        fun keys(requested: Set<BlankNode>, prefix: String): Map<BlankNode, String> {
            val wanted = ArrayList<BlankNodeGraphNode>(requested.size)
            for (term in requested) {
                val node = byTerm[term] ?: node(term).also { drain(requested = true) }
                if (node.present) wanted += node
            }
            if (wanted.isEmpty()) return emptyMap()
            describeContext()
            flattenLists()

            val n = nodes.size
            val downHi = LongArray(n)
            val downLo = LongArray(n)
            val upHi = LongArray(n)
            val upLo = LongArray(n)
            closure(downHi, downLo, down = true)
            closure(upHi, upLo, down = false)
            val keyHi = LongArray(n) { BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.mix(downHi[it], downLo[it]), upHi[it]), upLo[it]) }
            val keyLo = LongArray(n) { BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.mix(downLo[it] xor BlankNodeHash.ALT, downHi[it]), upLo[it]), upHi[it]) }

            val classes = HashMap<BlankNodeColour, ArrayList<BlankNodeGraphNode>>()
            for (node in wanted) classes.getOrPut(BlankNodeColour(keyHi[node.index], keyLo[node.index])) { ArrayList(1) }
            for (node in nodes) {
                if (node.present) classes[BlankNodeColour(keyHi[node.index], keyLo[node.index])]?.add(node)
            }

            val ordinals = HashMap<Int, Int>()
            if (classes.values.any { it.size > 1 }) {
                val order = BlankNodeDuplicateOrder(nodes, components, firstRootEdge, byTerm, ::blankObjectsOf, keyHi, keyLo)
                for (members in classes.values) {
                    if (members.size == 1) continue
                    order.sort(members)
                    members.forEachIndexed { position, member -> ordinals[member.index] = position + 1 }
                }
            }
            val result = HashMap<BlankNode, String>(wanted.size * 2)
            for (node in wanted) {
                val key = prefix + BlankNodeHash.hex(keyHi[node.index]) + BlankNodeHash.hex(keyLo[node.index])
                val ordinal = ordinals[node.index] ?: 1
                result[node.term] = if (ordinal == 1) key else "$key-$ordinal"
            }
            return result
        }

        // ---- reading the graph ----

        private fun find(subject: RdfResource?, predicate: Iri?, obj: RdfTerm?): List<RdfTriple> {
            stats.lookups++
            lookups++
            return graph.find(subject, predicate, obj)
        }

        private fun scanned(): BlankNodeScan? {
            scan?.let { return it }
            if (lookups < maxLookups) return null
            stats.fullReads++
            val index = BlankNodeScan()
            for (t in graph.getTriplesSequence()) {
                val s = t.subject
                val o = t.obj
                if (s is BlankNode) index.bySubject.getOrPut(s) { ArrayList(4) }.add(t)
                if (o is BlankNode) {
                    index.byObject.getOrPut(o) { ArrayList(2) }.add(t)
                    if (s is Iri) index.byRootEdge.getOrPut(BlankNodeRootEdge(s, t.predicate)) { ArrayList(2) }.add(t)
                }
                if (t.predicate == RDF.reifies) index.reifies.add(t)
            }
            scan = index
            return index
        }

        private fun triplesOf(node: BlankNode): List<RdfTriple> = scanned()?.let { it.bySubject[node].orEmpty() } ?: find(node, null, null)

        private fun triplesTo(node: BlankNode): List<RdfTriple> = scanned()?.let { it.byObject[node].orEmpty() } ?: find(null, null, node)

        private fun blankObjectsOf(edge: BlankNodeRootEdge): List<RdfTriple> =
            scanned()?.let { it.byRootEdge[edge].orEmpty() } ?: find(edge.subject, edge.predicate, null).filter { it.obj is BlankNode }

        private fun reifiesTriples(): List<RdfTriple> = scanned()?.reifies ?: find(null, RDF.reifies, null)

        private fun node(term: BlankNode): BlankNodeGraphNode =
            byTerm[term] ?: BlankNodeGraphNode(term, nodes.size).also {
                byTerm[term] = it
                nodes += it
                queue += it
            }

        private fun drain(requested: Boolean) {
            val id = components++
            firstRootEdge += null
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                node.component = id
                describe(node, requested)
            }
        }

        private fun describe(n: BlankNodeGraphNode, requested: Boolean) {
            stats.describedNodes++
            for (t in triplesOf(n.term)) {
                n.present = true
                val p = t.predicate
                when (val o = t.obj) {
                    is BlankNode -> {
                        val m = node(o)
                        val label = label(BlankNodeHash.DOWN, p)
                        n.down.add(label, m.index)
                        m.up.add(label, n.index)
                        if (p == RDF.first) {
                            cell(n).firstNodes += m.index
                        } else if (p == RDF.rest) {
                            val c = cell(n)
                            c.restCount++
                            c.restNode = m.index
                            m.restIn++
                        }
                    }
                    is TripleTerm -> {
                        inner.clear()
                        hashLocal(BlankNodeHash.OUT, p, o, inner)
                        n.addOwn(outHi, outLo)
                        val template = outHi
                        val base = label(BlankNodeHash.TERM, p)
                        inner.toList().forEachIndexed { position, b ->
                            val m = node(b)
                            val label = BlankNodeHash.mix(BlankNodeHash.mix(base, template), position.toLong())
                            n.down.add(label, m.index)
                            m.up.add(label, n.index)
                        }
                    }
                    else -> {
                        hashLocal(BlankNodeHash.OUT, p, o, null)
                        n.addOwn(outHi, outLo)
                        if (p == RDF.first) {
                            val c = cell(n)
                            c.firstLocals += outHi
                            c.firstLocals += outLo
                        } else if (p == RDF.rest) {
                            val c = cell(n)
                            c.restCount++
                            c.restHi = outHi
                            c.restLo = outLo
                        }
                    }
                }
            }
            for (t in triplesTo(n.term)) {
                n.present = true
                val s = t.subject
                if (s is BlankNode) {
                    node(s)
                } else if (s is Iri) {
                    hashLocal(BlankNodeHash.IN, t.predicate, s, null)
                    n.addIn(outHi, outLo)
                    rootEdge(n, BlankNodeRootEdge(s, t.predicate), requested)
                }
            }
            for (t in reified[n.term].orEmpty()) {
                n.present = true
                val s = t.subject
                if (s is BlankNode) {
                    node(s)
                } else if (s is Iri) {
                    inner.clear()
                    hashLocal(BlankNodeHash.OUT, t.predicate, t.obj, inner)
                    val template = outHi
                    val positions = inner.toList()
                    hashLocal(BlankNodeHash.IN, t.predicate, s, null)
                    val subjectHi = outHi
                    val subjectLo = outLo
                    positions.forEachIndexed { position, b ->
                        if (b == n.term) {
                            n.addIn(
                                BlankNodeHash.mix(BlankNodeHash.mix(subjectHi, template), position.toLong()),
                                BlankNodeHash.mix(BlankNodeHash.mix(subjectLo, template), position.toLong()),
                            )
                        }
                    }
                }
            }
        }

        private fun rootEdge(n: BlankNodeGraphNode, edge: BlankNodeRootEdge, requested: Boolean) {
            if (requested) contextEdges += edge
            val current = firstRootEdge[n.component]
            if (current == null || edge < current) firstRootEdge[n.component] = edge
        }

        private fun cell(n: BlankNodeGraphNode): BlankNodeCell = n.cell ?: BlankNodeCell().also { n.cell = it }

        private fun describeContext() {
            for (edge in contextEdges.toList()) {
                val siblings = blankObjectsOf(edge)
                if (siblings.size > MAX_SIBLINGS) continue
                for (t in siblings) {
                    val o = t.obj
                    if (o is BlankNode && !byTerm.containsKey(o)) {
                        node(o)
                        drain(requested = false)
                    }
                }
            }
        }

        private fun collectBlankNodes(term: RdfTerm, into: MutableSet<BlankNode>, depth: Int) {
            when (term) {
                is BlankNode -> into += term
                is TripleTerm ->
                    if (depth < MAX_TRIPLE_TERM_DEPTH) {
                        collectBlankNodes(term.triple.subject, into, depth + 1)
                        collectBlankNodes(term.triple.obj, into, depth + 1)
                    }
                else -> Unit
            }
        }

        // ---- lists ----

        private fun flattenLists() {
            for (head in nodes) {
                if (head.cell == null || head.restIn != 0) continue
                val cells = ArrayList<BlankNodeGraphNode>()
                cells += head
                var current = head
                while (true) {
                    val c = current.cell ?: break
                    if (c.restCount != 1 || c.restNode < 0) break
                    val next = nodes[c.restNode]
                    if (next.restIn != 1 || next === head) break
                    cells += next
                    current = next
                }
                for (i in cells.indices) {
                    val cell = cells[i]
                    val position = i.toLong()
                    if (i > 0) {
                        val previous = cells[i - 1]
                        previous.down.remove(restLabel, cell.index)
                        cell.up.remove(restLabel, previous.index)
                        cell.up.add(BlankNodeHash.mix(BlankNodeHash.CELL_OF, position), head.index)
                    }
                    val c = cell.cell ?: continue
                    for (memberIndex in c.firstNodes) {
                        val member = nodes[memberIndex]
                        member.up.remove(firstLabel, cell.index)
                        member.up.add(BlankNodeHash.ITEM_OF, head.index)
                        if (i > 0) head.down.add(BlankNodeHash.mix(BlankNodeHash.ITEM, position), memberIndex)
                    }
                    if (i > 0) {
                        for (k in 0 until c.firstLocals.size step 2) {
                            head.addOwn(
                                BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.ITEM, position), c.firstLocals[k]),
                                BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.ITEM xor BlankNodeHash.ALT, position), c.firstLocals[k + 1]),
                            )
                        }
                    }
                }
                val size = cells.size.toLong()
                head.addOwn(BlankNodeHash.mix(BlankNodeHash.LENGTH, size), BlankNodeHash.mix(BlankNodeHash.LENGTH xor BlankNodeHash.ALT, size))
                val last = cells.last().cell
                if (last != null && last.restCount == 1 && last.restNode < 0) {
                    head.addOwn(BlankNodeHash.mix(BlankNodeHash.TAIL, last.restHi), BlankNodeHash.mix(BlankNodeHash.TAIL xor BlankNodeHash.ALT, last.restLo))
                } else {
                    head.addOwn(BlankNodeHash.mix(BlankNodeHash.TAIL, BlankNodeHash.OPEN), BlankNodeHash.mix(BlankNodeHash.TAIL xor BlankNodeHash.ALT, BlankNodeHash.OPEN))
                }
            }
        }

        // ---- hashing ----

        private fun closure(hi: LongArray, lo: LongArray, down: Boolean) {
            val n = nodes.size
            val baseHi = LongArray(n)
            val baseLo = LongArray(n)
            for (node in nodes) {
                val i = node.index
                if (down) {
                    baseHi[i] = BlankNodeHash.mix(node.ownHi, node.ownCount.toLong())
                    baseLo[i] = BlankNodeHash.mix(node.ownLo xor BlankNodeHash.ALT, node.ownCount.toLong())
                } else if (node.inCount == 0 && node.up.size == 0) {
                    baseHi[i] = BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.ROOT, node.ownHi), node.ownCount.toLong())
                    baseLo[i] = BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.ROOT xor BlankNodeHash.ALT, node.ownLo), node.ownCount.toLong())
                } else {
                    baseHi[i] = BlankNodeHash.mix(node.inHi, node.inCount.toLong())
                    baseLo[i] = BlankNodeHash.mix(node.inLo xor BlankNodeHash.ALT, node.inCount.toLong())
                }
                hi[i] = BlankNodeHash.nodeHi(baseHi[i], baseLo[i], 0, 0, 0)
                lo[i] = BlankNodeHash.nodeLo(baseHi[i], baseLo[i], 0, 0, 0)
            }
            val nextHi = LongArray(n)
            val nextLo = LongArray(n)
            for (round in 0 until DEPTH_ROUNDS) {
                var changed = false
                for (node in nodes) {
                    val i = node.index
                    val links = if (down) node.down else node.up
                    var accHi = 0L
                    var accLo = 0L
                    for (k in 0 until links.size) {
                        val target = links.targets[k]
                        accHi += BlankNodeHash.edgeHi(links.labels[k], hi[target], lo[target])
                        accLo += BlankNodeHash.edgeLo(links.labels[k], hi[target], lo[target])
                    }
                    nextHi[i] = BlankNodeHash.nodeHi(baseHi[i], baseLo[i], accHi, accLo, links.size)
                    nextLo[i] = BlankNodeHash.nodeLo(baseHi[i], baseLo[i], accHi, accLo, links.size)
                    if (nextHi[i] != hi[i] || nextLo[i] != lo[i]) changed = true
                }
                if (!changed) break
                nextHi.copyInto(hi)
                nextLo.copyInto(lo)
            }
        }

        private fun predicateId(predicate: Iri): Long =
            predicateIds.getOrPut(predicate.value) {
                digest.reset()
                digest.update('P'.code.toByte())
                put(predicate.value)
                long(digest.digest(), 0)
            }

        private fun label(kind: Long, predicate: Iri): Long = BlankNodeHash.mix(kind, predicateId(predicate))

        private fun hashLocal(direction: Long, predicate: Iri, term: RdfTerm, blankNodes: MutableList<BlankNode>?) {
            val id = predicateId(predicate)
            digest.reset()
            putLong(direction)
            putLong(id)
            feed(term, blankNodes, 0)
            val bytes = digest.digest()
            outHi = long(bytes, 0)
            outLo = long(bytes, 8)
        }

        private fun feed(term: RdfTerm, blankNodes: MutableList<BlankNode>?, depth: Int) {
            when (term) {
                is Iri -> {
                    digest.update('I'.code.toByte())
                    put(term.value)
                }
                is BlankNode -> {
                    digest.update('B'.code.toByte())
                    blankNodes?.add(term)
                }
                is LangString -> {
                    digest.update('L'.code.toByte())
                    put(term.lexical)
                    put(term.normalizedLang)
                    put(term.direction?.name ?: "")
                }
                is Literal -> {
                    digest.update('D'.code.toByte())
                    put(term.lexical)
                    put(term.datatype.value)
                }
                is TripleTerm ->
                    if (depth >= MAX_TRIPLE_TERM_DEPTH) {
                        digest.update('X'.code.toByte())
                    } else {
                        digest.update('T'.code.toByte())
                        feed(term.triple.subject, blankNodes, depth + 1)
                        put(term.triple.predicate.value)
                        feed(term.triple.obj, blankNodes, depth + 1)
                    }
                else -> {
                    digest.update('?'.code.toByte())
                    put(term.toString())
                }
            }
        }

        private fun put(text: String) {
            putLong(text.length.toLong())
            digest.updateUtf16Units(text, textBuffer)
        }

        private fun putLong(value: Long) {
            for (shift in 56 downTo 0 step 8) digest.update((value ushr shift).toByte())
        }

        private fun long(bytes: ByteArray, offset: Int): Long {
            var value = 0L
            for (i in 0 until 8) value = (value shl 8) or (bytes[offset + i].toLong() and 0xff)
            return value
        }
    }
}
