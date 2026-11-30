// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfTriple

/** The triples that touch a blank node, read in one pass over the graph. */
internal class BlankNodeScan {
    val bySubject = HashMap<BlankNode, MutableList<RdfTriple>>()
    val byObject = HashMap<BlankNode, MutableList<RdfTriple>>()
    val byRootEdge = HashMap<BlankNodeRootEdge, MutableList<RdfTriple>>()
    val reifies = ArrayList<RdfTriple>()
}

/** Links of a node: parallel arrays of a label hash and the index of the node at the other end. */
internal class BlankNodeLinks {
    var labels = LongArray(2)
    var targets = IntArray(2)
    var size = 0

    fun add(label: Long, target: Int) {
        if (size == labels.size) {
            labels = labels.copyOf(size * 2)
            targets = targets.copyOf(size * 2)
        }
        labels[size] = label
        targets[size] = target
        size++
    }

    fun remove(label: Long, target: Int) {
        for (i in 0 until size) {
            if (labels[i] == label && targets[i] == target) {
                size--
                labels[i] = labels[size]
                targets[i] = targets[size]
                return
            }
        }
    }
}

/** What a blank node says as an RDF list cell. */
internal class BlankNodeCell {
    val firstNodes = ArrayList<Int>(1)

    /** Hash pairs of the `rdf:first` values that are not blank nodes. */
    val firstLocals = ArrayList<Long>(2)
    var restCount = 0
    var restNode = -1
    var restHi = 0L
    var restLo = 0L
}

internal class BlankNodeGraphNode(val term: BlankNode, val index: Int) {
    var component = -1

    /** False for a requested node that has no triple in the graph. */
    var present = false

    /** Accumulated hashes of the triples to IRIs, literals and triple terms. */
    var ownHi = 0L
    var ownLo = 0L
    var ownCount = 0

    /** Accumulated hashes of the triples from IRI subjects. */
    var inHi = 0L
    var inLo = 0L
    var inCount = 0

    /** Links to the blank nodes this node points to, and to the blank nodes that own it. */
    val down = BlankNodeLinks()
    val up = BlankNodeLinks()
    var cell: BlankNodeCell? = null

    /** Number of blank nodes whose `rdf:rest` is this node. */
    var restIn = 0

    fun addOwn(hi: Long, lo: Long) {
        ownHi += hi
        ownLo += lo
        ownCount++
    }

    fun addIn(hi: Long, lo: Long) {
        inHi += hi
        inLo += lo
        inCount++
    }
}

/** An IRI and predicate with blank-node objects: where a component hangs off the named part of the graph. */
internal data class BlankNodeRootEdge(val subject: Iri, val predicate: Iri) : Comparable<BlankNodeRootEdge> {
    override fun compareTo(other: BlankNodeRootEdge): Int {
        val bySubject = subject.value.compareTo(other.subject.value)
        return if (bySubject != 0) bySubject else predicate.value.compareTo(other.predicate.value)
    }
}

internal data class BlankNodeColour(val hi: Long, val lo: Long)

internal data class BlankNodeTiedGroup(val hi: Long, val lo: Long, val component: Int)

/** Hash tags, MurmurHash3 mixing, and hex formatting shared by [BlankNodeKeys] and [BlankNodeDuplicateOrder]. */
internal object BlankNodeHash {
    const val DOWN: Long = 0x646f776eL
    const val TERM: Long = 0x7465726dL
    const val UP: Long = 0x7570L
    const val OUT: Long = 0x3eL
    const val IN: Long = 0x3cL
    const val ITEM: Long = 0x6974656dL
    const val ITEM_OF: Long = 0x6974656d6f66L
    const val CELL_OF: Long = 0x63656c6c6f66L
    const val LENGTH: Long = 0x6c656e67L
    const val TAIL: Long = 0x7461696cL
    const val OPEN: Long = 0x6f70656eL
    const val ROOT: Long = 0x726f6f74L
    const val SINGLED: Long = 0x73696e67L
    const val ALT: Long = 0x5bd1e9955bd1e995L
    const val GOLDEN: Long = -0x61c8864680b583ebL

    val ZERO: BlankNodeColour = BlankNodeColour(0, 0)

    private val HEX = "0123456789abcdef".toCharArray()

    /** MurmurHash3's 64-bit finaliser. */
    fun scramble(value: Long): Long {
        var h = value
        h = h xor (h ushr 33)
        h *= -0xae502812aa7333L
        h = h xor (h ushr 33)
        h *= -0x3b314601e57a13adL
        h = h xor (h ushr 33)
        return h
    }

    /** Order-dependent combination of two values. */
    fun mix(a: Long, b: Long): Long = scramble(java.lang.Long.rotateLeft(a, 29) xor scramble(b + GOLDEN))

    fun edgeHi(label: Long, hi: Long, lo: Long): Long = mix(mix(label, hi), lo)

    fun edgeLo(label: Long, hi: Long, lo: Long): Long = mix(mix(label xor ALT, lo), hi)

    fun nodeHi(baseHi: Long, baseLo: Long, accHi: Long, accLo: Long, count: Int): Long =
        mix(mix(mix(mix(baseHi, baseLo), accHi), accLo), count.toLong())

    fun nodeLo(baseHi: Long, baseLo: Long, accHi: Long, accLo: Long, count: Int): Long =
        mix(mix(mix(mix(baseLo xor ALT, baseHi), accLo), accHi), count.toLong())

    fun hex(value: Long): String {
        val out = CharArray(16)
        for (i in 0 until 16) out[i] = HEX[((value ushr (60 - 4 * i)) and 0xf).toInt()]
        return String(out)
    }
}

/** The canonical order of the nodes that share a key (see [BlankNodeKeys], "Unique within a graph"). */
internal class BlankNodeDuplicateOrder(
    private val nodes: List<BlankNodeGraphNode>,
    private val components: Int,
    private val firstRootEdge: List<BlankNodeRootEdge?>,
    private val byTerm: Map<BlankNode, BlankNodeGraphNode>,
    private val blankObjectsOf: (BlankNodeRootEdge) -> List<RdfTriple>,
    keyHi: LongArray,
    keyLo: LongArray,
) {
    private val stableHi = keyHi.copyOf()
    private val stableLo = keyLo.copyOf()
    private val canonHi = LongArray(nodes.size)
    private val canonLo = LongArray(nodes.size)
    private val members: Array<IntArray> by lazy(LazyThreadSafetyMode.NONE) {
        val lists = Array(components) { ArrayList<Int>() }
        for (node in nodes) lists[node.component].add(node.index)
        Array(components) { lists[it].toIntArray() }
    }
    private val refined = BooleanArray(components)
    private val labelled = BooleanArray(components)
    private val positions = HashMap<Int, Int>()
    private val signatures = arrayOfNulls<BlankNodeColour>(components)
    private val profiles = HashMap<Int, BlankNodeColour>()
    private val distance = IntArray(nodes.size) { -1 }
    private var canonWork = 0L
    private var profileWork = 0L

    fun sort(nodesOfClass: ArrayList<BlankNodeGraphNode>) {
        for (node in nodesOfClass) {
            if (!refined[node.component]) {
                refined[node.component] = true
                refine(members[node.component], stableHi, stableLo)
            }
        }
        val tied = HashMap<BlankNodeTiedGroup, Int>()
        for (node in nodesOfClass) {
            tied.merge(BlankNodeTiedGroup(stableHi[node.index], stableLo[node.index], node.component), 1, Int::plus)
        }
        for ((group, count) in tied) {
            val component = group.component
            if (count > 1 && !labelled[component] && members[component].size <= BlankNodeKeys.MAX_CANON_NODES) {
                labelled[component] = true
                canon(members[component])
            }
        }
        nodesOfClass.sortWith(
            Comparator<BlankNodeGraphNode> { a, b -> stableHi[a.index].compareTo(stableHi[b.index]) }
                .thenComparator { a, b -> stableLo[a.index].compareTo(stableLo[b.index]) }
                .thenComparator { a, b -> canonHi[a.index].compareTo(canonHi[b.index]) }
                .thenComparator { a, b -> canonLo[a.index].compareTo(canonLo[b.index]) }
                .thenComparator { a, b -> compareColours(signature(a.component), signature(b.component)) }
                .thenComparator { a, b -> compareColours(profile(a.index), profile(b.index)) }
                .thenComparator { a, b -> compareComponents(a.component, b.component) }
                .thenComparator { a, b -> a.index.compareTo(b.index) },
        )
    }

    private fun compareColours(a: BlankNodeColour, b: BlankNodeColour): Int {
        val byHi = a.hi.compareTo(b.hi)
        return if (byHi != 0) byHi else a.lo.compareTo(b.lo)
    }

    private fun signature(component: Int): BlankNodeColour =
        signatures[component] ?: run {
            var hi = 0L
            var lo = 0L
            for (i in members[component]) {
                hi += BlankNodeHash.mix(stableHi[i], stableLo[i])
                lo += BlankNodeHash.mix(stableLo[i] xor BlankNodeHash.ALT, stableHi[i])
            }
            val size = members[component].size.toLong()
            BlankNodeColour(BlankNodeHash.mix(hi, size), BlankNodeHash.mix(lo, size)).also { signatures[component] = it }
        }

    private fun profile(index: Int): BlankNodeColour =
        profiles.getOrPut(index) {
            if (profileWork > BlankNodeKeys.MAX_PROFILE_WORK) return@getOrPut BlankNodeHash.ZERO
            val reached = ArrayList<Int>()
            distance[index] = 0
            reached += index
            var at = 0
            while (at < reached.size) {
                val node = nodes[reached[at++]]
                val next = distance[node.index] + 1
                for (pass in 0..1) {
                    val links = if (pass == 0) node.down else node.up
                    for (k in 0 until links.size) {
                        val target = links.targets[k]
                        if (distance[target] < 0) {
                            distance[target] = next
                            reached += target
                        }
                    }
                }
            }
            var hi = 0L
            var lo = 0L
            var visits = reached.size.toLong()
            for (i in reached) {
                val node = nodes[i]
                for (pass in 0..1) {
                    val links = if (pass == 0) node.down else node.up
                    val direction = if (pass == 0) 0L else BlankNodeHash.UP
                    visits += links.size
                    for (k in 0 until links.size) {
                        val target = links.targets[k]
                        val ends = BlankNodeHash.mix(distance[i].toLong(), distance[target].toLong())
                        val label = BlankNodeHash.mix(ends, links.labels[k] xor direction)
                        hi += BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.mix(label, stableHi[i]), stableLo[i]), BlankNodeHash.mix(stableHi[target], stableLo[target]))
                        lo += BlankNodeHash.mix(BlankNodeHash.mix(BlankNodeHash.mix(label xor BlankNodeHash.ALT, stableLo[i]), stableHi[i]), BlankNodeHash.mix(stableLo[target], stableHi[target]))
                    }
                }
            }
            for (i in reached) distance[i] = -1
            profileWork += visits
            BlankNodeColour(hi, lo)
        }

    private fun compareComponents(a: Int, b: Int): Int {
        if (a == b) return 0
        val edgeA = firstRootEdge[a]
        val edgeB = firstRootEdge[b]
        if (edgeA == null || edgeB == null) {
            return if (edgeA == null && edgeB == null) a.compareTo(b) else if (edgeA == null) 1 else -1
        }
        val byEdge = edgeA.compareTo(edgeB)
        if (byEdge != 0) return byEdge
        val byPosition = position(a, edgeA).compareTo(position(b, edgeB))
        return if (byPosition != 0) byPosition else a.compareTo(b)
    }

    private fun position(component: Int, edge: BlankNodeRootEdge): Int =
        positions.getOrPut(component) {
            blankObjectsOf(edge).indexOfFirst { t -> (t.obj as? BlankNode)?.let { byTerm[it]?.component } == component }
        }

    private fun refine(component: IntArray, hi: LongArray, lo: LongArray) {
        val nextHi = LongArray(component.size)
        val nextLo = LongArray(component.size)
        var distinct = distinct(component, hi, lo)
        for (round in 0..component.size) {
            canonWork += component.size
            for (j in component.indices) {
                val node = nodes[component[j]]
                var accHi = 0L
                var accLo = 0L
                for (k in 0 until node.down.size) {
                    val target = node.down.targets[k]
                    accHi += BlankNodeHash.edgeHi(node.down.labels[k], hi[target], lo[target])
                    accLo += BlankNodeHash.edgeLo(node.down.labels[k], hi[target], lo[target])
                }
                for (k in 0 until node.up.size) {
                    val target = node.up.targets[k]
                    accHi += BlankNodeHash.edgeHi(node.up.labels[k] xor BlankNodeHash.UP, hi[target], lo[target])
                    accLo += BlankNodeHash.edgeLo(node.up.labels[k] xor BlankNodeHash.UP, hi[target], lo[target])
                }
                val count = node.down.size + node.up.size
                nextHi[j] = BlankNodeHash.nodeHi(hi[node.index], lo[node.index], accHi, accLo, count)
                nextLo[j] = BlankNodeHash.nodeLo(hi[node.index], lo[node.index], accHi, accLo, count)
            }
            for (j in component.indices) {
                hi[component[j]] = nextHi[j]
                lo[component[j]] = nextLo[j]
            }
            val now = distinct(component, hi, lo)
            if (now == distinct) break
            distinct = now
        }
    }

    private fun distinct(component: IntArray, hi: LongArray, lo: LongArray): Int {
        val seen = HashSet<BlankNodeColour>(component.size * 2)
        for (i in component) seen += BlankNodeColour(hi[i], lo[i])
        return seen.size
    }

    private fun canon(component: IntArray) {
        for (i in component) {
            canonHi[i] = stableHi[i]
            canonLo[i] = stableLo[i]
        }
        for (step in component.indices) {
            val group = smallestTiedGroup(component) ?: break
            if (canonWork > 2 * BlankNodeKeys.MAX_CANON_WORK) break
            var choice = group[0]
            if (group.size > BlankNodeKeys.MAX_CANON_CHOICES || canonWork > BlankNodeKeys.MAX_CANON_WORK) {
                for (candidate in group) {
                    if (compareColours(profile(candidate), profile(choice)) < 0) choice = candidate
                }
            }
            if (group.size <= BlankNodeKeys.MAX_CANON_CHOICES && canonWork <= BlankNodeKeys.MAX_CANON_WORK) {
                val savedHi = LongArray(component.size) { canonHi[component[it]] }
                val savedLo = LongArray(component.size) { canonLo[component[it]] }
                var bestHi = 0L
                var bestLo = 0L
                var first = true
                for (candidate in group) {
                    singleOut(candidate)
                    refine(component, canonHi, canonLo)
                    var sumHi = 0L
                    var sumLo = 0L
                    for (i in component) {
                        sumHi += BlankNodeHash.mix(canonHi[i], canonLo[i])
                        sumLo += BlankNodeHash.mix(canonLo[i] xor BlankNodeHash.ALT, canonHi[i])
                    }
                    for (j in component.indices) {
                        canonHi[component[j]] = savedHi[j]
                        canonLo[component[j]] = savedLo[j]
                    }
                    if (first || sumHi < bestHi || (sumHi == bestHi && sumLo < bestLo)) {
                        first = false
                        bestHi = sumHi
                        bestLo = sumLo
                        choice = candidate
                    }
                }
            }
            singleOut(choice)
            refine(component, canonHi, canonLo)
        }
    }

    private fun singleOut(index: Int) {
        val hi = canonHi[index]
        val lo = canonLo[index]
        canonHi[index] = BlankNodeHash.mix(BlankNodeHash.mix(hi, lo), BlankNodeHash.SINGLED)
        canonLo[index] = BlankNodeHash.mix(BlankNodeHash.mix(lo xor BlankNodeHash.ALT, hi), BlankNodeHash.SINGLED)
    }

    private fun smallestTiedGroup(component: IntArray): IntArray? {
        val sorted =
            component.sortedWith(
                Comparator<Int> { a, b -> canonHi[a].compareTo(canonHi[b]) }
                    .thenComparator { a, b -> canonLo[a].compareTo(canonLo[b]) }
                    .thenComparator { a, b -> a.compareTo(b) },
            )
        var start = 0
        while (start < sorted.size) {
            var end = start + 1
            while (end < sorted.size && canonHi[sorted[end]] == canonHi[sorted[start]] && canonLo[sorted[end]] == canonLo[sorted[start]]) end++
            if (end - start > 1) return IntArray(end - start) { sorted[start + it] }
            start = end
        }
        return null
    }
}
