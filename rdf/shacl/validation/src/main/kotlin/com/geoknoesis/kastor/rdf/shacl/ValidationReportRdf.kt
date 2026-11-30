// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.TrueLiteral
import com.geoknoesis.kastor.rdf.FalseLiteral
import com.geoknoesis.kastor.rdf.bnode
import com.geoknoesis.kastor.rdf.dsl.GraphDsl
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.SHACL

/**
 * Serializes this in-memory report to an RDF graph using `sh:ValidationReport` and `sh:ValidationResult`
 * ([SHACL validation reports](https://www.w3.org/TR/shacl/#validation-report)).
 *
 * `sh:conforms` mirrors [ValidationReport.isValid]: per SHACL, a report conforms only when it has no
 * validation results of any severity. `sh:resultPath` is exported in full: engines that populate
 * [ValidationViolation.resultPathNode] get their complete path structure copied (with fresh blank nodes
 * per result; see copyPathStructure for shared blank nodes); otherwise a single IRI or a sequence of IRIs from [ValidationViolation.path] is used.
 * `sh:resultMessage` uses [ValidationViolation.resultMessages] (the shape's `sh:message` values, language
 * tags preserved) when present, else the engine message.
 *
 * Kastor extension properties ([KastorShaclVocabulary], namespace `https://kastor.geoknoesis.com/ns/shacl#`, declared
 * in the vocabulary document [KastorShaclVocabulary.VOCABULARY_RESOURCE]) carry what the SHACL report vocabulary
 * cannot express; consumers of the standard vocabulary can ignore them:
 * - `ksh:resultStatus` marks a result that reports an **undecided** constraint ([ValidationViolation.isUndecided])
 *   rather than a failure: `ksh:UndefinedRecursion`, `ksh:PatternTimeout` or `ksh:PatternTooComplex`
 *   ([ValidationViolation.resultStatus]). Without it an RDF consumer could not tell the two apart: such a result has
 *   the severity and constraint component a failure would have.
 * - `ksh:reifier` names the reifier of a `sh:reifierShape` result (its `sh:value` is the object of the reified
 *   triple, so several reifiers of one triple would otherwise be indistinguishable).
 * - `ksh:warning`, on the report node, carries the message of each report-level [ValidationWarning] (one without a
 *   [ValidationWarning.resource]), e.g. a construct skipped under [UnsupportedFeatureHandling.IGNORE_WITH_WARNING].
 *   A conforming report thus keeps a trace of what was not validated. A warning about a resource is exported as a
 *   `sh:ValidationResult` of severity `sh:Warning`, as before.
 *
 * When [ValidationReport.violationsTruncated] is true, not every violation from the engine is represented
 * in this serialization.
 */
@JvmOverloads
public fun ValidationReport.toShaclValidationReportRdf(
    reportNode: RdfResource = bnode("ValidationReport"),
): RdfGraph =
    Rdf.graph {
        val report = this@toShaclValidationReportRdf
        reportNode - RDF.type - SHACL.ValidationReport
        reportNode - SHACL.conforms - if (report.isValid) TrueLiteral else FalseLiteral
        // One copy of each source constraint blank node for the whole report (results share it, as they share the node).
        val sourceConstraintCopies = SourceConstraintCopies()
        report.violations.forEachIndexed { idx, v ->
            val row = bnode("resultV$idx")
            reportNode - SHACL.result - row
            addValidationResult(row, v, "resultV${idx}_", sourceConstraintCopies)
        }
        report.warnings.forEachIndexed { idx, w ->
            val res = w.resource
            if (res == null) {
                reportNode - KastorShaclVocabulary.warning - w.message
                return@forEachIndexed
            }
            val row = bnode("resultW$idx")
            reportNode - SHACL.result - row
            row - RDF.type - SHACL.ValidationResult
            row - SHACL.focusNode - res
            row - SHACL.resultSeverity - SHACL.Warning
            row - SHACL.resultMessage - w.message
            w.shapeUri?.let { parseReportShapeRef(it) }?.let { row - SHACL.sourceShape - it }
        }
    }

private fun GraphDsl.addValidationResult(
    row: BlankNode,
    v: ValidationViolation,
    bnodePrefix: String,
    sourceConstraintCopies: SourceConstraintCopies,
) {
    row - RDF.type - SHACL.ValidationResult
    row - SHACL.focusNode - v.focusNode
    row - SHACL.resultSeverity - (v.resultSeverityIri?.let { Iri(it) } ?: v.severity.toShaclSeverityIri())
    if (v.resultMessages.isNotEmpty()) {
        v.resultMessages.forEach { row - SHACL.resultMessage - it }
    } else {
        row - SHACL.resultMessage - v.message
    }
    v.shapeUri?.let { parseReportShapeRef(it) }?.let { row - SHACL.sourceShape - it }
    (v.sourceConstraintComponent?.let { Iri(it) } ?: v.constraint.constraintType.toSourceConstraintComponentIri())?.let { cc ->
        row - SHACL.sourceConstraintComponent - cc
    }
    val pathNode = v.resultPathNode
    if (pathNode != null) {
        row - SHACL.resultPath - copyPathStructure(pathNode, v.resultPathTriples, bnodePrefix)
    } else {
        simpleResultPath(v.path, bnodePrefix)?.let { pathTerm ->
            row - SHACL.resultPath - pathTerm
        }
    }
    v.value?.let { row - SHACL.value - it }
    v.sourceConstraint?.let { row - SHACL.sourceConstraint - copySourceConstraint(it, v, sourceConstraintCopies) }
    v.resultAnnotations.forEach { (property, values) -> values.forEach { row - property - it } }
    // Kastor extensions (never in the sh: namespace): an undecided constraint is told apart from a failure, and a
    // sh:reifierShape result names its reifier.
    v.resultStatus?.let { row - KastorShaclVocabulary.resultStatus - it }
    (v.context[ValidationViolation.REIFIER_CONTEXT_KEY] as? RdfTerm)?.let { row - KastorShaclVocabulary.reifier - it }
}

/**
 * The most nodes the unfolded copy of one `sh:resultPath` may have. Up to it, the copy is a tree, as the W3C test
 * suite expects (`path-complex-002`: `( _:inv _:inv )` is reported as two `sh:inversePath` nodes); beyond it (a path
 * whose blank nodes are shared level after level unfolds exponentially) the copy shares nodes as the source does.
 */
private const val MAX_UNFOLDED_RESULT_PATH_NODES = 1024

/**
 * Copies a blank-node path structure with fresh blank nodes, so that results never share path nodes. A blank node
 * referenced several times in the shapes graph (e.g. `( _:inv _:inv )`) is unfolded per occurrence, as a tree, when
 * the tree has at most [MAX_UNFOLDED_RESULT_PATH_NODES] nodes; otherwise (or on a cycle) each source blank node gets
 * one copy, shared as in the source, so the copy is never larger than [triples]. List cells named with IRIs keep
 * their IRI; their `rdf:first` / `rdf:rest` triples are copied too.
 */
private fun GraphDsl.copyPathStructure(root: RdfTerm, triples: List<com.geoknoesis.kastor.rdf.RdfTriple>, prefix: String): RdfTerm {
    if (root !is BlankNode) return root
    val bySubject = triples.groupBy { it.subject }
    fun described(term: RdfTerm): Boolean = term is BlankNode || (term is RdfResource && term in bySubject)
    // The size of the unfolded tree, memoised per node and capped: a cycle or a tree beyond the limit is "too large".
    val sizes = HashMap<RdfTerm, Int>()
    val tooLarge = MAX_UNFOLDED_RESULT_PATH_NODES + 1
    fun treeSize(term: RdfTerm, depth: Int): Int {
        if (!described(term)) return 0
        sizes[term]?.let { return it }
        if (depth > MAX_UNFOLDED_RESULT_PATH_NODES) return tooLarge
        sizes[term] = tooLarge // a node reached again before its size is known lies on a cycle
        var size = 1
        for (t in bySubject[term].orEmpty()) size = minOf(tooLarge, size + treeSize(t.obj, depth + 1))
        sizes[term] = size
        return size
    }
    var counter = 0
    if (treeSize(root, 0) <= MAX_UNFOLDED_RESULT_PATH_NODES) {
        fun copy(term: RdfTerm): RdfTerm {
            if (!described(term)) return term
            val copied: RdfResource = if (term is BlankNode) bnode("${prefix}p${counter++}") else term as RdfResource
            for (t in bySubject[term].orEmpty()) triple(copied, t.predicate, copy(t.obj))
            return copied
        }
        return copy(root)
    }
    val copies = HashMap<RdfResource, RdfResource>()
    val pending = ArrayDeque<RdfResource>()
    fun copyOf(term: RdfTerm): RdfTerm {
        if (!described(term)) return term
        val resource = term as RdfResource
        copies[resource]?.let { return it }
        val copy: RdfResource = if (term is BlankNode) bnode("${prefix}p${counter++}") else resource
        copies[resource] = copy
        pending.addLast(resource)
        return copy
    }
    val result = copyOf(root)
    while (pending.isNotEmpty()) {
        val node = pending.removeFirst()
        val copy = copies.getValue(node)
        for (t in bySubject[node].orEmpty()) triple(copy, t.predicate, copyOf(t.obj))
    }
    return result
}

/** The copies of the source constraint blank nodes written in one report: their labels, by shapes graph and node. */
private class SourceConstraintCopies {
    val names = java.util.IdentityHashMap<SourceConstraintTriples, HashMap<BlankNode, BlankNode>>()
    val written = java.util.IdentityHashMap<SourceConstraintTriples, IntArray>()
    var labels = 0
}

/**
 * The `sh:sourceConstraint` value of [v] in the results graph: [source] itself, or, when [v] carries the shapes graph
 * of its deep copy ([SOURCE_CONSTRAINT_TRIPLES_CONTEXT_KEY]), the copy, written here. The copy is walked one blank node
 * at a time, from [source] through the blank-node objects of the triples written ([SourceConstraintTriples.of]). Its
 * blank nodes get labels of their own (`sourceConstraint<k>`), one per source blank node for the whole report
 * ([copies]): each one is written once, so shared structure is written once, a cycle ends where it closes, and all the
 * copies of a report hold at most the shapes graph. The copy cannot merge with the report's own blank nodes. A
 * `sh:focusNode` or `sh:value` that is the same blank node as the source constraint is not relabelled, so it does
 * not co-refer with the copy.
 */
private fun GraphDsl.copySourceConstraint(source: RdfTerm, v: ValidationViolation, copies: SourceConstraintCopies): RdfTerm {
    val shapes = v.context[SOURCE_CONSTRAINT_TRIPLES_CONTEXT_KEY] as? SourceConstraintTriples
    if (source !is BlankNode || shapes == null) return source
    val names = copies.names.getOrPut(shapes) { HashMap() }
    names[source]?.let { return it }
    val written = copies.written.getOrPut(shapes) { IntArray(1) }
    val pending = ArrayDeque<BlankNode>()
    fun name(node: BlankNode): BlankNode = names.getOrPut(node) {
        pending.addLast(node)
        bnode("sourceConstraint${copies.labels++}")
    }
    val root = name(source)
    while (pending.isNotEmpty()) {
        val node = pending.removeFirst()
        val copy = names.getValue(node)
        for (t in shapes.of(node)) {
            // Each blank node is written once, so this bound is never reached; it guards the loop all the same.
            check(++written[0] <= shapes.maxTriples) { "sh:sourceConstraint copies exceed their shapes graph" }
            val obj = t.obj
            triple(copy, t.predicate, if (obj is BlankNode) name(obj) else obj)
        }
    }
    return root
}

internal fun ViolationSeverity.toShaclSeverityIri(): Iri =
    when (this) {
        ViolationSeverity.INFO -> SHACL.Info
        ViolationSeverity.WARNING -> SHACL.Warning
        ViolationSeverity.VIOLATION,
        ViolationSeverity.ERROR,
        -> SHACL.Violation
        ViolationSeverity.DEBUG -> SHACL.Debug
        ViolationSeverity.TRACE -> SHACL.Trace
    }

private fun parseReportShapeRef(id: String): RdfResource? =
    when {
        id.startsWith("_:") -> BlankNode(id.removePrefix("_:"))
        id.contains(':') -> Iri(id)
        else -> null
    }

/** Single IRI, or a sequence path of IRIs rendered as an RDF list. */
private fun GraphDsl.simpleResultPath(path: List<RdfTerm>?, prefix: String): RdfTerm? {
    val p = path ?: return null
    if (p.isEmpty()) return null
    if (p.size == 1) return p.single() as? Iri
    if (p.any { it !is Iri }) return null
    val cells = p.indices.map { bnode("${prefix}seq$it") }
    p.forEachIndexed { i, term ->
        cells[i] - RDF.first - term
        cells[i] - RDF.rest - (cells.getOrNull(i + 1) ?: RDF.nil)
    }
    return cells.first()
}
