// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.metrics.compute

import com.geoknoesis.kastor.ontoquality.metrics.GraphMetricsSection
import com.geoknoesis.kastor.ontoquality.metrics.ImportsMetrics
import com.geoknoesis.kastor.ontoquality.metrics.MetricsConfig
import com.geoknoesis.kastor.ontoquality.metrics.OwlEntityCounts
import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.SKOS
import kotlin.math.min

internal object GraphScanner {
    private val VERSION_HINT = Regex("\\d+\\.\\d+")

    private fun subjectKey(s: RdfResource): String =
        when (s) {
            is Iri -> s.value
            is BlankNode -> s.toString()
        }

    private fun excluded(cfg: MetricsConfig, iri: String): Boolean = cfg.excludedNamespaces.any { iri.startsWith(it) }

    private val OWL_SOME_VALUES_FROM = "${OWL.namespace}someValuesFrom"
    private val OWL_ALL_VALUES_FROM = "${OWL.namespace}allValuesFrom"
    private val OWL_ON_CLASS = "${OWL.namespace}onClass"
    private val OWL_INTERSECTION_OF = "${OWL.namespace}intersectionOf"
    private val OWL_UNION_OF = "${OWL.namespace}unionOf"
    private val RDF_FIRST = "${RDF.namespace}first"
    private val RDF_REST = "${RDF.namespace}rest"

    /**
     * The anonymous class-expression nodes of [start]: the node itself and, through `owl:intersectionOf` /
     * `owl:unionOf` lists (nested to any depth), every blank-node operand. A defined class
     * (`owl:equivalentClass [ owl:intersectionOf ( :Base [ a owl:Restriction … ] ) ]`) has its restrictions there.
     * Iterative, and each node and list cell is visited once, so malformed (cyclic) lists terminate.
     */
    private fun expressionNodes(
        start: String,
        operandLists: Map<String, List<String>>,
        listFirst: Map<String, String>,
        listRest: Map<String, String>,
    ): Set<String> {
        if (start !in operandLists) return setOf(start)
        val seen = LinkedHashSet<String>()
        val cells = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(start)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (!seen.add(node)) continue
            for (head in operandLists[node].orEmpty()) {
                var cell: String? = head
                while (cell != null && cells.add(cell)) {
                    listFirst[cell]?.let(queue::addLast)
                    cell = listRest[cell]
                }
            }
        }
        return seen
    }

    fun scan(graph: RdfGraph, config: MetricsConfig): ScanBundle {
        val owlThing = OWL.Thing.value
        val owlNothing = "${OWL.namespace}Nothing"
        val state = ScanState()
        for (triple in graph.getTriplesSequence()) {
            recordTriple(state, triple, config, owlThing)
        }

        val namedClasses = collectNamedClasses(state, config, owlThing, owlNothing)
        val objectProperties = state.objectPropSubjects.filter { !excluded(config, it) }.toSet()
        val datatypeProperties = state.datatypePropSubjects.filter { !excluded(config, it) }.toSet()
        val annotationProperties = state.annotationPropSubjects.filter { !excluded(config, it) }.toSet()
        val allProperties = objectProperties + datatypeProperties + annotationProperties

        val classHierarchy = buildClassHierarchy(namedClasses, state.subclassPairs, owlThing)
        val associations =
            buildPropertyAssociations(
                state = state,
                namedClasses = namedClasses,
                usableProperties = objectProperties + datatypeProperties,
                datatypeProperties = datatypeProperties,
                superClassesOf = classHierarchy.superClassesOf,
            )

        var annOnClasses = namedClasses.sumOf { state.annotationCounts[it] ?: 0L }
        annOnClasses += GraphScannerHelpers.countCustomAnnotationAssertions(graph, namedClasses, annotationProperties)

        val (classesWithInstances, instanceAssertionCount) = collectInstanceStats(state.typeAssertions, namedClasses)
        val hierarchy =
            computeHierarchyDp(
                namedClasses = namedClasses,
                cycleParticipants = classHierarchy.cycleParticipants,
                superClassesOf = classHierarchy.superClassesOf,
                subClassChildrenOf = classHierarchy.subClassChildrenOf,
                leaves = classHierarchy.leaves,
                maxCap = config.maxDepthCap,
            )

        val iq =
            IntermediateQuantities(
                namedClasses = namedClasses,
                objectProperties = objectProperties,
                datatypeProperties = datatypeProperties,
                annotationProperties = annotationProperties,
                allProperties = allProperties,
                subClassChildrenOf = classHierarchy.subClassChildrenOf,
                superClassesOf = classHierarchy.superClassesOf,
                leaves = classHierarchy.leaves,
                roots = classHierarchy.roots,
                cycleParticipants = classHierarchy.cycleParticipants,
                propertiesOfClass = associations.propertiesOfClass,
                datatypePropertyDomainAssertions = associations.datatypePropertyDomainAssertions,
                annotationAssertionsOnClasses = annOnClasses,
                classesWithInstances = classesWithInstances,
                instanceAssertionCount = instanceAssertionCount,
                subClassEdgeCount = classHierarchy.superClassesOf.values.sumOf { it.size.toLong() },
                propertyUsageCount = associations.propertyUsageCount,
                ditDepthOf = hierarchy.depthOf,
                // Double.toLong() saturates at Long.MAX_VALUE.
                pathsFromThingToLeaves = hierarchy.pathCount.toLong(),
                pathCount = hierarchy.pathCount,
                totalPathLength = hierarchy.totalPathLength,
                couplingsOf = associations.couplingsOf,
                hierarchyTraversalSteps = hierarchy.steps,
            )

        return ScanBundle(
            graphMetrics = buildGraphMetrics(state),
            owlEntityCounts = buildOwlEntityCounts(state, config, namedClasses, allProperties),
            intermediate = iq,
            skosScratch = state.skos,
            imports = buildImportsMetrics(state.importsList),
            // Ontology headers — second pass
            ontologyHeaders = GraphScannerHelpers.buildOntologyHeaders(graph, state.ontologySubjects),
        )
    }

    private fun recordTriple(state: ScanState, t: RdfTriple, config: MetricsConfig, owlThing: String) {
        state.tripleCount++
        val p = t.predicate.value
        state.distinctPredicates.add(p)

        val sk = subjectKey(t.subject)
        state.distinctSubjects.add(sk)
        if (t.subject is BlankNode) state.blankNodeSubjects++

        when (val o = t.obj) {
            is Iri -> {
                state.distinctObjects.add(o.value)
                state.iriObjects++
            }
            is Literal -> {
                state.literalObjects++
                state.distinctObjects.add(TermKeys.literalKey(o))
            }
            is BlankNode, is TripleTerm -> TermKeys.objectKey(o)?.let(state.distinctObjects::add)
            else -> Unit // Var, etc.
        }

        val subIri = (t.subject as? Iri)?.value
        val objIri = (t.obj as? Iri)?.value

        if (t.predicate == RDF.type && objIri != null) {
            recordTypeTriple(state, sk, subIri, objIri, config)
        }
        recordHierarchyAndExpressionTriple(state, t, p, sk, subIri, objIri, owlThing)
        recordPropertyAndMetaTriple(state, t.predicate, p, subIri, objIri)
        if (subIri != null && objIri != null) {
            recordSkosTriple(state.skos, t.predicate, subIri, objIri)
        }
    }

    private fun recordTypeTriple(
        state: ScanState,
        sk: String,
        subIri: String?,
        objIri: String,
        config: MetricsConfig,
    ) {
        state.distinctClassesUsed.add(objIri)
        state.typeAssertions.add(sk to objIri)
        val isExcluded = subIri != null && excluded(config, subIri)
        if (subIri != null && !isExcluded) {
            when (objIri) {
                OWL.Class.value -> state.owlClassSubjects.add(subIri)
                RDFS.Class.value -> state.rdfsClassSubjects.add(subIri)
                OWL.ObjectProperty.value -> state.objectPropSubjects.add(subIri)
                OWL.DatatypeProperty.value -> state.datatypePropSubjects.add(subIri)
                OWL.AnnotationProperty.value -> state.annotationPropSubjects.add(subIri)
                OWL.Ontology.value -> state.ontologySubjects.add(subIri)
                OWL.NamedIndividual.value -> state.individualSubjects.add(subIri)
                SKOS.Concept.value -> state.skos.concepts.add(subIri)
                SKOS.ConceptScheme.value -> state.skos.schemes.add(subIri)
            }
        }
        state.skos.recordCollectionType(sk, objIri, isExcluded)
        if (objIri == OWL.Restriction.value) state.restrictionSubjects.add(sk)
    }

    private fun recordHierarchyAndExpressionTriple(
        state: ScanState,
        t: RdfTriple,
        p: String,
        sk: String,
        subIri: String?,
        objIri: String?,
        owlThing: String,
    ) {
        if (t.predicate == RDFS.subClassOf && subIri != null && objIri != null && objIri != owlThing) {
            state.subclassPairs.add(subIri to objIri)
        }
        if ((t.predicate == RDFS.subClassOf || t.predicate == OWL.equivalentClass) && subIri != null && t.obj is BlankNode) {
            state.classExpressionLinks.add(subIri to t.obj.toString())
        }
        if (t.obj is BlankNode && t.subject is BlankNode) {
            when (p) {
                OWL_INTERSECTION_OF, OWL_UNION_OF -> state.operandLists.getOrPut(sk) { mutableListOf() }.add(t.obj.toString())
                RDF_FIRST -> state.listFirst[sk] = t.obj.toString()
                RDF_REST -> state.listRest[sk] = t.obj.toString()
            }
        }
        if (t.predicate == OWL.onProperty && objIri != null) {
            state.onPropertyOf.getOrPut(sk) { mutableSetOf() }.add(objIri)
        }
        if ((p == OWL_SOME_VALUES_FROM || p == OWL_ALL_VALUES_FROM || p == OWL_ON_CLASS) && objIri != null) {
            state.restrictionFillers.getOrPut(sk) { mutableSetOf() }.add(objIri)
        }
    }

    private fun recordPropertyAndMetaTriple(
        state: ScanState,
        predicate: Iri,
        p: String,
        subIri: String?,
        objIri: String?,
    ) {
        if (subIri == null) return
        if (p in GraphScannerHelpers.STANDARD_ANNOTATION_PREDICATES) {
            state.bumpAnnotation(subIri)
        }
        if (objIri == null) return
        when (predicate) {
            RDFS.domain -> state.domainPairs.add(subIri to objIri)
            RDFS.range -> state.rangePairs.add(subIri to objIri)
            OWL.imports -> state.importsList.add(objIri)
            else -> Unit
        }
    }

    private fun recordSkosTriple(skos: SkosScratch, predicate: Iri, subIri: String, objIri: String) {
        // SKOS structural / mapping (concept-dependent coverage metrics resolved in SkosCalculators)
        when (predicate) {
            SKOS.broader -> {
                skos.broaderEdges++
                skos.parentToNarrowers.getOrPut(objIri) { mutableSetOf() }.add(subIri)
            }
            SKOS.narrower -> {
                skos.narrowerEdges++
                skos.parentToNarrowers.getOrPut(subIri) { mutableSetOf() }.add(objIri)
            }
            SKOS.related -> {
                skos.relatedEdges++
                skos.relatedPairs.add(subIri to objIri)
            }
            SKOS.broaderTransitive -> skos.broaderTransitiveEdges++
            SKOS.narrowerTransitive -> skos.narrowerTransitiveEdges++
            SKOS.exactMatch -> skos.exactMatchEdges++
            SKOS.closeMatch -> skos.closeMatchEdges++
            SKOS.broaderMatch -> skos.broadMatchEdges++
            SKOS.narrowerMatch -> skos.narrowMatchEdges++
            SKOS.relatedMatch -> skos.relatedMatchEdges++
            else -> Unit
        }
    }

    private fun collectNamedClasses(
        state: ScanState,
        config: MetricsConfig,
        owlThing: String,
        owlNothing: String,
    ): Set<String> {
        fun includeClass(iri: String): Boolean = !excluded(config, iri) && iri != owlThing && iri != owlNothing

        val candidates = LinkedHashSet<String>()
        candidates.addAll(state.owlClassSubjects)
        candidates.addAll(state.rdfsClassSubjects)
        for ((child, parent) in state.subclassPairs) {
            if (includeClass(child)) candidates.add(child)
            if (includeClass(parent)) candidates.add(parent)
        }
        return candidates.filter(::includeClass).toSet()
    }

    private fun buildClassHierarchy(
        namedClasses: Set<String>,
        subclassPairs: List<Pair<String, String>>,
        owlThing: String,
    ): ClassHierarchy {
        val subChildren = mutableMapOf<String, MutableSet<String>>()
        val superMap = mutableMapOf<String, MutableSet<String>>()
        for ((child, parent) in subclassPairs) {
            if (child !in namedClasses || parent !in namedClasses || parent == owlThing) continue
            subChildren.getOrPut(parent) { mutableSetOf() }.add(child)
            superMap.getOrPut(child) { mutableSetOf() }.add(parent)
        }
        val subClassChildrenOf = subChildren.mapValues { it.value.toSet() }
        val superClassesOf = superMap.mapValues { it.value.toSet() }
        val cycleParticipants = CycleDetector.cycleParticipants(namedClasses, superClassesOf)
        val roots =
            namedClasses
                .filter { r ->
                    r !in cycleParticipants &&
                        superClassesOf[r].orEmpty().none { it in namedClasses && it !in cycleParticipants }
                }
                .toSet()
        val leaves =
            namedClasses
                .filter { l ->
                    l !in cycleParticipants &&
                        subClassChildrenOf[l].orEmpty().none { it in namedClasses && it !in cycleParticipants }
                }
                .toSet()
        return ClassHierarchy(subClassChildrenOf, superClassesOf, cycleParticipants, roots, leaves)
    }

    private fun buildPropertyAssociations(
        state: ScanState,
        namedClasses: Set<String>,
        usableProperties: Set<String>,
        datatypeProperties: Set<String>,
        superClassesOf: Map<String, Set<String>>,
    ): PropertyAssociations {
        val restrictionsOfClass = collectClassRestrictions(state, namedClasses)
        val propertiesOfClass = collectPropertiesOfClass(state, namedClasses, usableProperties, restrictionsOfClass)
        val couplingsOf = collectCouplingsOf(state, namedClasses, usableProperties, superClassesOf, restrictionsOfClass)
        val dtDomAssertions =
            propertiesOfClass.values.sumOf { props -> props.count { it in datatypeProperties }.toLong() }
        val propertyUsageCount = propertiesOfClass.values.sumOf { it.size.toLong() }
        return PropertyAssociations(
            propertiesOfClass = propertiesOfClass.mapValues { it.value.toSet() },
            couplingsOf = couplingsOf.mapValues { it.value.toSet() },
            datatypePropertyDomainAssertions = dtDomAssertions,
            propertyUsageCount = propertyUsageCount,
        )
    }

    private fun collectClassRestrictions(state: ScanState, namedClasses: Set<String>): List<Pair<String, String>> {
        // A restriction may sit directly on the class or inside owl:intersectionOf / owl:unionOf lists (defined classes).
        val restrictionsOfClass = mutableListOf<Pair<String, String>>()
        for ((cls, node) in state.classExpressionLinks) {
            if (cls !in namedClasses) continue
            for (expr in expressionNodes(node, state.operandLists, state.listFirst, state.listRest)) {
                if (expr in state.onPropertyOf) restrictionsOfClass.add(cls to expr)
            }
        }
        return restrictionsOfClass
    }

    private fun collectPropertiesOfClass(
        state: ScanState,
        namedClasses: Set<String>,
        usableProperties: Set<String>,
        restrictionsOfClass: List<Pair<String, String>>,
    ): Map<String, MutableSet<String>> {
        // P_C: declared object/datatype properties used by a named class via rdfs:domain or an owl:Restriction.
        val propertiesOfClass = mutableMapOf<String, MutableSet<String>>()
        for ((prop, dom) in state.domainPairs) {
            if (dom !in namedClasses || prop !in usableProperties) continue
            propertiesOfClass.getOrPut(dom) { mutableSetOf() }.add(prop)
        }
        for ((cls, node) in restrictionsOfClass) {
            for (prop in state.onPropertyOf[node].orEmpty()) {
                if (prop in usableProperties) propertiesOfClass.getOrPut(cls) { mutableSetOf() }.add(prop)
            }
        }
        return propertiesOfClass
    }

    private fun collectCouplingsOf(
        state: ScanState,
        namedClasses: Set<String>,
        usableProperties: Set<String>,
        superClassesOf: Map<String, Set<String>>,
        restrictionsOfClass: List<Pair<String, String>>,
    ): Map<String, MutableSet<String>> {
        // CBOOnto related classes: Sup_C ∪ Assoc_C, where Assoc_C holds named-class ranges of properties whose
        // rdfs:domain is C and named-class fillers of restrictions (on usable properties) attached to C.
        val rangesOf = state.rangePairs.groupBy({ it.first }, { it.second })
        val couplingsOf = mutableMapOf<String, MutableSet<String>>()
        for ((cls, parents) in superClassesOf) couplingsOf.getOrPut(cls) { mutableSetOf() }.addAll(parents)
        for ((prop, dom) in state.domainPairs) {
            if (dom !in namedClasses || prop !in usableProperties) continue
            for (range in rangesOf[prop].orEmpty()) {
                if (range in namedClasses && range != dom) couplingsOf.getOrPut(dom) { mutableSetOf() }.add(range)
            }
        }
        for ((cls, node) in restrictionsOfClass) {
            if (state.onPropertyOf[node].orEmpty().none { it in usableProperties }) continue
            for (filler in state.restrictionFillers[node].orEmpty()) {
                if (filler in namedClasses && filler != cls) couplingsOf.getOrPut(cls) { mutableSetOf() }.add(filler)
            }
        }
        return couplingsOf
    }

    private fun collectInstanceStats(
        typeAssertions: List<Pair<String, String>>,
        namedClasses: Set<String>,
    ): Pair<Set<String>, Long> {
        val classesWithInstances = mutableSetOf<String>()
        val instanceAssertions = mutableSetOf<Pair<String, String>>()
        for ((subj, typ) in typeAssertions) {
            if (typ !in namedClasses) continue
            classesWithInstances.add(typ)
            instanceAssertions.add(subj to typ)
        }
        return classesWithInstances to instanceAssertions.size.toLong()
    }

    private fun buildImportsMetrics(importsList: List<String>): ImportsMetrics {
        val distinctImports = importsList.distinct()
        val versioned = distinctImports.count { VERSION_HINT.containsMatchIn(it) }.toLong()
        return ImportsMetrics(
            importStatements = importsList.size.toLong(),
            importedIris = distinctImports.sorted(),
            versionedImports = versioned,
            unversionedImports = distinctImports.size.toLong() - versioned,
        )
    }

    private fun buildGraphMetrics(state: ScanState): GraphMetricsSection =
        GraphMetricsSection(
            tripleCount = state.tripleCount,
            distinctSubjectCount = state.distinctSubjects.size.toLong(),
            distinctPredicateCount = state.distinctPredicates.size.toLong(),
            distinctObjectCount = state.distinctObjects.size.toLong(),
            blankNodeSubjectCount = state.blankNodeSubjects,
            literalObjectCount = state.literalObjects,
            iriObjectCount = state.iriObjects,
            distinctClassesUsed = state.distinctClassesUsed.size.toLong(),
        )

    private fun buildOwlEntityCounts(
        state: ScanState,
        config: MetricsConfig,
        namedClasses: Set<String>,
        allProperties: Set<String>,
    ): OwlEntityCounts =
        OwlEntityCounts(
            owlClasses = state.owlClassSubjects.count { !excluded(config, it) }.toLong(),
            rdfsClasses = state.rdfsClassSubjects.count { !excluded(config, it) }.toLong(),
            owlObjectProperties = state.objectPropSubjects.count { !excluded(config, it) }.toLong(),
            owlDatatypeProperties = state.datatypePropSubjects.count { !excluded(config, it) }.toLong(),
            owlAnnotationProperties = state.annotationPropSubjects.count { !excluded(config, it) }.toLong(),
            owlOntologies = state.ontologySubjects.size.toLong(),
            owlNamedIndividuals = state.individualSubjects.count { !excluded(config, it) }.toLong(),
            owlRestrictions = state.restrictionSubjects.size.toLong(),
            totalNamedClasses = namedClasses.size.toLong(),
            totalProperties = allProperties.size.toLong(),
        )

    private class HierarchyDp(
        val depthOf: Map<String, Int>,
        val pathCount: Double,
        val totalPathLength: Double,
        val steps: Long,
    )

    /**
     * One iterative pass in topological (Kahn) order over the acyclic part of the named hierarchy;
     * no recursion, so arbitrarily deep chains do not consume the call stack.
     *
     * Paths start at owl:Thing (depth 0), per OQuaRE: every root — including an isolated class with neither
     * superclasses nor subclasses — is a direct child of owl:Thing.
     *
     * - `depth(c)` = 1 for roots, else `max(depth(parent) + 1)`, capped at [maxCap] (the cap bounds the
     *   reported value only, never the traversal). Cycle participants get depth 0 and are excluded.
     * - `paths(c)` = 1 for roots, else `sum(paths(parent))` — memoized, so a lattice with 2^n Thing-to-leaf
     *   paths costs O(V + E) instead of enumerating paths.
     * - `length(c)` = total edge length of all Thing-to-c paths = 1 for roots, else
     *   `sum(length(parent) + paths(parent))`.
     *
     * Counts are doubles: they stay exact up to 2^53 and only overflow to +Infinity beyond ~1e308.
     */
    private fun computeHierarchyDp(
        namedClasses: Set<String>,
        cycleParticipants: Set<String>,
        superClassesOf: Map<String, Set<String>>,
        subClassChildrenOf: Map<String, Set<String>>,
        leaves: Set<String>,
        maxCap: Int,
    ): HierarchyDp {
        fun acyclic(c: String) = c in namedClasses && c !in cycleParticipants

        val remainingParents = HashMap<String, Int>()
        val queue = ArrayDeque<String>()
        val depth = HashMap<String, Int>()
        val paths = HashMap<String, Double>()
        val lengths = HashMap<String, Double>()
        for (c in namedClasses) {
            if (!acyclic(c)) continue
            val parents = superClassesOf[c].orEmpty().count { acyclic(it) }
            remainingParents[c] = parents
            if (parents == 0) {
                queue.addLast(c)
                depth[c] = min(1, maxCap)
                paths[c] = 1.0
                lengths[c] = 1.0
            }
        }
        var steps = 0L
        while (queue.isNotEmpty()) {
            val c = queue.removeFirst()
            steps++
            val d = depth.getValue(c)
            val p = paths.getValue(c)
            val len = lengths.getValue(c)
            for (child in subClassChildrenOf[c].orEmpty()) {
                if (!acyclic(child)) continue
                steps++
                depth[child] = maxOf(depth[child] ?: 0, min(d + 1, maxCap))
                paths[child] = (paths[child] ?: 0.0) + p
                lengths[child] = (lengths[child] ?: 0.0) + len + p
                val left = remainingParents.getValue(child) - 1
                remainingParents[child] = left
                if (left == 0) queue.addLast(child)
            }
        }

        val depthOf = HashMap<String, Int>()
        for (c in namedClasses) depthOf[c] = if (c in cycleParticipants) 0 else depth[c] ?: 0
        var pathCount = 0.0
        var totalLength = 0.0
        for (leaf in leaves) {
            pathCount += paths[leaf] ?: 0.0
            totalLength += lengths[leaf] ?: 0.0
        }
        return HierarchyDp(depthOf, pathCount, totalLength, steps)
    }
}
