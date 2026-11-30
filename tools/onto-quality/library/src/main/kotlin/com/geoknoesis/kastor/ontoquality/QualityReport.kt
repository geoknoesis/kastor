// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality

import com.geoknoesis.kastor.ontoquality.catalog.ShapeCatalog
import com.geoknoesis.kastor.ontoquality.catalog.ShapeMetadata
import com.geoknoesis.kastor.ontoquality.explanation.BlankNodeKeys
import com.geoknoesis.kastor.ontoquality.explanation.ExplainedQualityReport
import com.geoknoesis.kastor.ontoquality.explanation.blankNodeReferences
import com.geoknoesis.kastor.ontoquality.explanation.escapeMarkdownInline
import com.geoknoesis.kastor.ontoquality.explanation.stabiliseBlankNodeLabels
import com.geoknoesis.kastor.ontoquality.integration.FindingPrioritizer
import com.geoknoesis.kastor.ontoquality.integration.MetricsContext
import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.shacl.ValidationReport
import com.geoknoesis.kastor.rdf.shacl.ValidationViolation
import com.geoknoesis.kastor.rdf.shacl.ViolationSeverity

public data class QualityReport(
    public val underlying: ValidationReport,
    public val findings: List<QualityFinding>,
    public val byCategory: Map<QualityCategory, List<QualityFinding>>,
    public val byTier: Map<QualityTier, List<QualityFinding>>,
    public val metricsContext: MetricsContext? = null,
) {
    public val conforms: Boolean get() = underlying.isValid

    public val violationCount: Int =
        underlying.violations.count {
            it.severity == ViolationSeverity.VIOLATION || it.severity == ViolationSeverity.ERROR
        }

    public val warningCount: Int =
        underlying.violations.count { it.severity == ViolationSeverity.WARNING } +
            underlying.warnings.size

    public val infoCount: Int =
        underlying.violations.count {
            it.severity == ViolationSeverity.INFO ||
                it.severity == ViolationSeverity.DEBUG ||
                it.severity == ViolationSeverity.TRACE
        }

    /** Counts aligned with [underlying] violation rows (after any merges performed before [from]). */
    public fun violationsBySeverity(): Map<ViolationSeverity, Int> =
        underlying.violations.groupingBy { it.severity }.eachCount()

    /**
     * True when the SHACL engine produced more results than it returned ([ValidationReport.violationsTruncated], see
     * `ValidationConfig.maxViolations`): [findings] and the counts above are then a prefix of the results, in engine
     * order (not the most severe first), and the reports say so. A gate must not treat a truncated report as complete.
     */
    public val truncated: Boolean get() = underlying.violationsTruncated

    /**
     * Plain-text report for terminals: per category, each finding with its severity, message, focus node (a blank
     * node by its stable key), result path and value when present, and pitfall. A [truncated] report says so under
     * the counts. Ontology-derived text is sanitised ([com.geoknoesis.kastor.ontoquality.OutputSanitizer.terminal]).
     */
    public fun describeText(): String = renderTextReport(this)

    /**
     * First [n] rows of [findings]. When [metricsContext] is non-null, [findings] is already sorted by importance
     * (then severity, then focus IRI), so this matches "top by importance" without re-sorting.
     */
    public fun topFindings(n: Int = 10): List<QualityFinding> = findings.take(n)

    /**
     * Human-readable Markdown report (default options: emoji severity markers, top-10 when metrics are on).
     *
     * Ontology-derived text (SHACL messages, which interpolate labels, and focus / shape IRIs) is untrusted and
     * rendered as escaped inline Markdown, like LLM text in [ExplainedQualityReport]: links, images, raw HTML,
     * headings and emphasis cannot form. The metrics summary and hints are tool-generated and kept as Markdown.
     *
     * Without [metricsContext], category sections list **VIOLATION** / **ERROR** rows only (executive-style digest).
     * With metrics, [topFindings] may surface warnings and info; per-category sections list **all** finding rows so
     * nothing promoted in "Top findings" is omitted below.
     */
    public fun describeMarkdown(): String = describeMarkdown(MarkdownReportOptions())

    public fun describeMarkdown(options: MarkdownReportOptions): String = buildString {
        appendLine("# Ontology quality report")
        appendLine()
        appendLine("- **Conforms:** `$conforms`")
        appendLine("- **Violation-level rows:** ${underlying.violations.count { it.severity == ViolationSeverity.VIOLATION || it.severity == ViolationSeverity.ERROR }}")
        appendLine("- **SHACL warnings (report):** ${underlying.warnings.size}")
        val ctx = metricsContext
        if (ctx == null) {
            val unlisted = findings.count { it.violation.severity != ViolationSeverity.VIOLATION && it.violation.severity != ViolationSeverity.ERROR }
            if (unlisted > 0) {
                appendLine(
                    "- **Not listed below:** $unlisted warning or info finding(s); the category sections list violation-level rows " +
                        "only (the text and JSON reports, and the Markdown report with metrics, list every finding).",
                )
            }
        }
        if (truncated) {
            appendLine(
                "- **Report truncated:** the validator stopped recording results after ${findings.size} finding(s); more exist " +
                    "and the counts above cover the listed findings only.",
            )
        }
        appendLine()
        if (ctx != null) {
            appendLine("## Top findings by importance")
            appendLine()
            appendLine(
                "These findings affect entities that are structurally central in the " +
                    "ontology — high fan-out, deep position, or many incoming references. " +
                    "Address these first.",
            )
            appendLine()
            val topN = options.maxTopFindings.coerceAtLeast(0)
            for (f in findings.take(topN)) {
                val focusIri = (f.violation.focusNode as? Iri)?.value
                val focusLabel = focusIri?.let { escapeMarkdownInline(markdownShortIri(it)) } ?: "(non-IRI focus)"
                val marker = markdownSeverityMarker(f.violation.severity, options.useAsciiSeverityMarkers)
                appendLine("### $marker $focusLabel — ${escapeMarkdownInline(markdownHeadline(f.stableMessage))}")
                val imp = focusIri?.let { ctx.entityImportance[it] ?: MetricsContext.DEFAULT_IMPORTANCE }
                    ?: MetricsContext.DEFAULT_IMPORTANCE
                val hintParts = mutableListOf<String>()
                focusIri?.let { ctx.entityHints[it] }?.trim()?.takeIf { it.isNotEmpty() }?.let(hintParts::add)
                hintParts.add("centrality ${"%.2f".format(java.util.Locale.ROOT, imp)}")
                appendLine("*${hintParts.joinToString("; ")}*")
                appendLine()
                val pit = f.pitfall?.shortLabel()?.let { " [$it]" } ?: ""
                appendLine("${escapeMarkdownInline(f.stableMessage.trimEnd())}$pit")
                val shape =
                    f.violation.shapeUri?.let { "Source shape: **${escapeMarkdownInline(markdownShortIri(it))}**" }
                if (shape != null) {
                    appendLine(shape)
                }
                appendLine()
            }
            appendLine("## Metrics summary")
            appendLine()
            appendLine(ctx.summary.trimEnd())
            appendLine()
            appendLine("## All findings by category")
            appendLine()
        }
        val categorySeverityFilter: (QualityFinding) -> Boolean =
            if (ctx != null) {
                // Keep Markdown consistent with "Top findings": include warnings/info when metrics mode is on.
                { true }
            } else {
                {
                    it.violation.severity == ViolationSeverity.VIOLATION ||
                        it.violation.severity == ViolationSeverity.ERROR
                }
            }
        for (cat in enumValues<QualityCategory>().sortedBy { it.name }) {
            val items = byCategory[cat].orEmpty().filter(categorySeverityFilter)
            if (items.isEmpty()) continue
            appendLine("## ${cat.name.replace('_', ' ')}")
            appendLine()
            for (f in items) {
                val pit = f.pitfall?.shortLabel()?.let { " — **$it**" } ?: ""
                appendLine("- ${escapeMarkdownInline(f.stableMessage)}$pit")
                appendLine("  - Focus: ${escapeMarkdownInline(FindingTerms.focus(f))}")
            }
            appendLine()
        }
    }

    public companion object {
        /**
         * @param dataGraph the validated graph; when given, findings on blank nodes get parse-independent
         *   [QualityFinding.blankNodeKeys]. Pass the **asserted** graph, not a reasoner's materialisation, so keys
         *   (and finding refs) do not depend on the reasoner. Blank nodes of the shapes graph (in a result path) are
         *   keyed on the shapes of [catalogs].
         */
        @JvmStatic
        @JvmOverloads
        public fun from(
            raw: ValidationReport,
            catalogs: List<ShapeCatalog>,
            metricsContext: MetricsContext? = null,
            dataGraph: RdfGraph? = null,
        ): QualityReport =
            fromKeyed(
                raw,
                catalogs,
                metricsContext,
                dataGraph?.let { blankNodeKeys(raw, it, null) { QualityChecker.mergeCatalogShapes(catalogs) } }.orEmpty(),
            )

        /**
         * Keys for the blank nodes of [raw] (see [QualityFinding.blankNodesOf]), computed only when a finding has one:
         * - on the [asserted] graph (`_:k...`);
         * - on the [materialised] graph (`_:i...`) only for blank nodes a reasoner introduced;
         * - on the [shapes] graph (`_:s...`) for the blank nodes of result paths, and for blank nodes found in neither
         *   data graph. The shapes graph is asked for only when it is needed.
         *
         * A blank node found in none of them (a `_:x` in message text that is no blank node) gets no key.
         */
        internal fun blankNodeKeys(
            raw: ValidationReport,
            asserted: RdfGraph,
            materialised: RdfGraph?,
            shapes: (() -> RdfGraph)? = null,
        ): Map<BlankNode, String> = blankNodeKeys(raw.violations, asserted, materialised, shapes)

        internal fun blankNodeKeys(
            violations: List<ValidationViolation>,
            asserted: RdfGraph,
            materialised: RdfGraph?,
            shapes: (() -> RdfGraph)? = null,
        ): Map<BlankNode, String> {
            val nodes = violations.flatMapTo(HashSet()) { QualityFinding.blankNodesOf(it) }
            if (nodes.isEmpty()) return emptyMap()
            val shapesGraph: RdfGraph? by lazy(LazyThreadSafetyMode.NONE) { shapes?.invoke() }
            var keys = emptyMap<BlankNode, String>()
            val pathNodes = violations.flatMapTo(HashSet()) { v ->
                v.path.orEmpty().filterIsInstance<BlankNode>() +
                    listOfNotNull(v.resultPathNode as? BlankNode, v.sourceConstraint as? BlankNode)
            }
            if (pathNodes.isNotEmpty()) shapesGraph?.let { keys = BlankNodeKeys.compute(it, pathNodes, prefix = "_:s") }
            if (keys.size < nodes.size) keys = keys + BlankNodeKeys.compute(asserted, nodes - keys.keys)
            if (keys.size < nodes.size && materialised != null && materialised !== asserted) {
                keys = keys + BlankNodeKeys.compute(materialised, nodes - keys.keys, prefix = "_:i")
            }
            if (keys.size < nodes.size) shapesGraph?.let { keys = keys + BlankNodeKeys.compute(it, nodes - keys.keys, prefix = "_:s") }
            return keys
        }

        /** [from] with blank-node keys computed by the caller ([blankNodeKeys]). */
        internal fun fromKeyed(
            raw: ValidationReport,
            catalogs: List<ShapeCatalog>,
            metricsContext: MetricsContext?,
            keys: Map<BlankNode, String>,
        ): QualityReport {
            val meta = catalogs.fold(emptyMap<String, ShapeMetadata>()) { acc, c -> acc + c.shapeMetadata }
            val rawFindings =
                raw.violations.map { v ->
                    val finding = QualityFinding.from(v, meta)
                    if (keys.isEmpty()) finding else finding.copy(blankNodeKeys = QualityFinding.blankNodesOf(v).mapNotNull { b -> keys[b]?.let { b to it } }.toMap())
                }
            val sorted =
                metricsContext?.let { FindingPrioritizer.sort(rawFindings, it.entityImportance) }
                    ?: FindingPrioritizer.sortDefault(rawFindings)
            val byCategory = sorted.groupBy { it.category }
            val byTier = sorted.groupBy { it.tier }
            return QualityReport(
                underlying = raw,
                findings = sorted,
                byCategory = byCategory,
                byTier = byTier,
                metricsContext = metricsContext,
            )
        }
    }
}

private fun markdownSeverityMarker(severity: ViolationSeverity, ascii: Boolean): String =
    if (ascii) {
        when (severity) {
            ViolationSeverity.VIOLATION -> "[VIOLATION]"
            ViolationSeverity.ERROR -> "[ERROR]"
            ViolationSeverity.WARNING -> "[WARNING]"
            ViolationSeverity.INFO -> "[INFO]"
            ViolationSeverity.DEBUG -> "[DEBUG]"
            ViolationSeverity.TRACE -> "[TRACE]"
        }
    } else {
        when (severity) {
            ViolationSeverity.VIOLATION,
            ViolationSeverity.ERROR,
            -> "🔴"
            ViolationSeverity.WARNING -> "🟡"
            ViolationSeverity.INFO,
            ViolationSeverity.DEBUG,
            ViolationSeverity.TRACE,
            -> "ⓘ"
        }
    }

private fun markdownShortIri(iri: String): String {
    val hash = iri.lastIndexOf('#')
    if (hash >= 0 && hash < iri.length - 1) return iri.substring(hash + 1)
    val slash = iri.lastIndexOf('/')
    if (slash >= 0 && slash < iri.length - 1) return iri.substring(slash + 1)
    return iri
}

private fun markdownHeadline(message: String): String {
    val line = message.lines().first().trim()
    return if (line.length <= 120) line else line.take(117).trimEnd() + "…"
}

/**
 * @property blankNodeKeys parse-independent keys for the blank nodes in [violation] (focus node, path, value and
 *   `_:label` references in the message), used
 *   by [com.geoknoesis.kastor.ontoquality.explanation.FindingRef]; empty when the data graph was not available.
 *   A key describes the content and the context of a node (see the module README) and is unique within a graph.
 */
public data class QualityFinding @JvmOverloads public constructor(
    public val violation: ValidationViolation,
    public val category: QualityCategory,
    public val pitfall: PitfallReference?,
    public val tier: QualityTier,
    public val blankNodeKeys: Map<BlankNode, String> = emptyMap(),
) {
    /**
     * The message of [violation] with the references (`_:label`) to the blank nodes of this finding replaced by their
     * [blankNodeKeys], so a message that interpolates a blank node (a SHACL-SPARQL `{$this}` or `{?other}`) is the
     * same on every parse. Only whole `_:label` references are replaced, never a label inside an IRI or a word.
     * Reports, refs and LLM prompts use this text.
     */
    public val stableMessage: String by lazy(LazyThreadSafetyMode.PUBLICATION) { stabiliseBlankNodeLabels(violation.message, blankNodeKeys) }

    public companion object {
        /**
         * Blank nodes referenced by [violation], including nested terms, paths, source constraints, reifiers and
         * `_:label` references in its message (a SHACL-SPARQL message can interpolate any variable).
         */
        internal fun blankNodesOf(violation: ValidationViolation): Set<BlankNode> =
            buildSet {
                fun collect(term: RdfTerm?, depth: Int = 0) {
                    require(depth <= 128) { "Finding triple term nesting exceeds 128 levels" }
                    when (term) {
                        is BlankNode -> add(term)
                        is TripleTerm -> {
                            collect(term.triple.subject, depth + 1)
                            collect(term.triple.obj, depth + 1)
                        }
                        else -> Unit
                    }
                }
                collect(violation.focusNode)
                collect(violation.value)
                violation.path?.forEach { collect(it) }
                collect(violation.resultPathNode)
                collect(violation.sourceConstraint)
                collect(violation.context[ValidationViolation.REIFIER_CONTEXT_KEY] as? RdfTerm)
                addAll(blankNodeReferences(violation.message))
            }

        public fun from(violation: ValidationViolation, shapeMetadata: Map<String, ShapeMetadata>): QualityFinding {
            val meta =
                violation.shapeUri?.let { shapeMetadata[it] }
                    ?: violation.violationCode?.let { code -> shapeMetadata[code] }
            return meta?.let { sm ->
                QualityFinding(
                    violation = violation,
                    category = sm.category,
                    pitfall = sm.pitfall,
                    tier = sm.tier,
                )
            }
                ?: QualityFinding(
                    violation = violation,
                    category = QualityCategory.UNCATEGORIZED,
                    pitfall = null,
                    tier = QualityTier.STRUCTURAL,
                )
        }
    }
}

public enum class QualityTier {
    STRUCTURAL,
    SEMANTIC,
    REASONING,
}

public sealed class PitfallReference {
    public data class Oops(public val number: String) : PitfallReference()

    public data class Skos(public val number: String) : PitfallReference()

    /** N-numbered pitfalls from onto-quality catalogue shapes (beyond OOPS! / SKOS numbering). */
    public data class OntoQuality(public val number: String) : PitfallReference()

    /** K-numbered pitfalls: Kastor pipeline / reasoning extensions (avoid colliding with [OntoQuality] N-codes). */
    public data class KastorExtension(public val code: String) : PitfallReference()

    public object Convention : PitfallReference()

    public fun shortLabel(): String =
        when (this) {
            is Oops -> "OOPS! $number"
            is Skos -> "SKOS $number"
            is OntoQuality -> "Onto-quality $number"
            is KastorExtension -> "Kastor $code"
            is Convention -> "Convention"
        }
}

public enum class QualityCategory {
    OWL_METADATA,
    OWL_ANNOTATIONS,
    OWL_PROPERTY_DECLARATIONS,
    OWL_HIERARCHY,
    OWL_VOCABULARY_INTEGRITY,
    OWL_INVERSES,
    OWL_DEPRECATION,
    OWL_NAMING,
    OWL_SEMANTICS,
    SKOS_CLASS_STRUCTURE,
    SKOS_LABELS,
    SKOS_SEMANTIC_RELATIONS,
    SKOS_CONCEPT_SCHEMES,
    SKOS_MAPPING,
    SKOS_COLLECTIONS,
    SKOS_NOTATIONS,
    DQ_INTEGRITY,
    DQ_FUNCTIONAL_DEPENDENCY,
    DQ_LISTED_VALUES,
    DQ_UNIQUENESS,
    FAIR_COMPLIANCE,
    URI_HYGIENE,
    LLM_CONSUMABILITY,
    OWL_ANTI_PATTERNS,
    MULTILINGUAL,
    VOCABULARY_REUSE,
    MAINTAINABILITY,
    RDF12_CONFORMANCE,
    UNCATEGORIZED,
}
