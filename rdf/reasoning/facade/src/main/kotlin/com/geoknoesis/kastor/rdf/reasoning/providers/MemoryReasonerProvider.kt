// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning.providers

import com.geoknoesis.kastor.rdf.xsd.XsdLexical
import com.geoknoesis.kastor.rdf.xsd.XsdNumbers
import com.geoknoesis.kastor.rdf.reasoning.*
import com.geoknoesis.kastor.rdf.*

/**
 * Default memory-based reasoner provider for RDFS reasoning.
 *
 * It is a dependency-free fallback: when a backend-specific RDFS reasoner (Jena, RDF4J) is on the
 * classpath the registry prefers that one (see [priority]).
 */
public class MemoryReasonerProvider : RdfReasonerProvider {

    public override fun getType(): String = "memory"

    public override val name: String = "Memory RDFS Reasoner"

    public override val version: String = "1.0.0"

    /** Lowest priority: only used when no backend-specific reasoner supports the requested type. */
    public override fun priority(): Int = -100

    public override fun createReasoner(config: ReasonerConfig): RdfReasoner {
        require(isSupported(config.reasonerType)) {
            "MemoryReasonerProvider only supports ReasonerType.RDFS, got ${config.reasonerType}"
        }
        return MemoryReasoner(config)
    }

    public override fun getCapabilities(): ReasonerCapabilities {
        return ReasonerCapabilities(
            supportedTypes = setOf(ReasonerType.RDFS),
            supportsIncrementalReasoning = false,
            supportsCustomRules = false,
            supportsExplanation = false,
            supportsConsistencyChecking = true,
            supportsClassification = true,
            typicalPerformance = PerformanceProfile.FAST
        )
    }

    public override fun getSupportedTypes(): List<ReasonerType> {
        return listOf(ReasonerType.RDFS)
    }

    public override fun isSupported(type: ReasonerType): Boolean {
        return type == ReasonerType.RDFS
    }
}

/**
 * In-memory RDFS reasoner computing the fixpoint of the RDFS entailment rules
 * [rdfs2](https://www.w3.org/TR/rdf11-mt/#patterns-of-rdfs-entailment-informative) (domain),
 * rdfs3 (range), rdfs5 (subPropertyOf transitivity), rdfs7 (property inheritance), rdfs9 (type
 * propagation along subClassOf) and rdfs11 (subClassOf transitivity).
 *
 * [ReasoningRule.RDFS_SUBCLASS] enables rdfs9 + rdfs11, [ReasoningRule.RDFS_SUBPROPERTY] rdfs5 + rdfs7,
 * [ReasoningRule.RDFS_DOMAIN] rdfs2 and [ReasoningRule.RDFS_RANGE] rdfs3. Axiomatic triples are not generated.
 *
 * Consistency: plain RDFS has no negation, so the only detectable inconsistency is an ill-typed literal of
 * a recognised XSD datatype (D-unsatisfiability); that is what [isConsistent] reports.
 *
 * [ReasonerConfig.customRules] are not supported: a configuration with any is rejected with
 * [IllegalArgumentException] instead of being reasoned over without them.
 */
public class MemoryReasoner(private val config: ReasonerConfig) : RdfReasoner {
    init {
        require(config.customRules.isEmpty()) {
            "The memory RDFS reasoner does not support custom rules (${config.customRules.size} given); " +
                "use a provider whose capabilities list supportsCustomRules, such as rdf-jena-reasoning"
        }
    }

    public override fun reason(graph: RdfGraph): ReasoningResult {
        val startTime = System.currentTimeMillis()
        val startNanos = System.nanoTime()
        val asserted = graph.getTriples()
        val closure = closure(asserted, startNanos = startNanos)
        val assertedSet = asserted.toHashSet()
        val inferredTriples = closure.filterNot { it in assertedSet }

        val classification = if (config.includeAxioms) performClassification(closure, startNanos = startNanos) else null
        val consistencyCheck = checkConsistency(asserted, startNanos = startNanos)
        val reasoningTime = java.time.Duration.ofMillis(System.currentTimeMillis() - startTime)

        val statistics = ReasoningStatistics(
            totalTriples = asserted.size,
            inferredTriples = inferredTriples.size,
            classesProcessed = countType(closure, RDFS_CLASS),
            propertiesProcessed = countType(closure, RDF_PROPERTY),
            rulesApplied = mapOf("rdfs" to inferredTriples.size),
            memoryUsage = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory(),
            cpuTime = reasoningTime
        )

        return ReasoningResult(
            originalGraph = graph,
            inferredTriples = inferredTriples,
            classification = classification,
            consistencyCheck = consistencyCheck,
            reasoningTime = reasoningTime,
            statistics = statistics
        )
    }

    public override fun isConsistent(graph: RdfGraph): Boolean {
        return checkConsistency(graph.getTriples()).isConsistent
    }

    public override fun getInferredTriples(graph: RdfGraph): List<RdfTriple> {
        return reason(graph).inferredTriples
    }

    public override fun classify(graph: RdfGraph): ClassificationResult {
        val startNanos = System.nanoTime()
        return performClassification(closure(graph.getTriples(), startNanos = startNanos), startNanos = startNanos)
    }

    public override fun validateOntology(graph: RdfGraph): ValidationReport {
        val startTime = System.currentTimeMillis()
        val startNanos = System.nanoTime()
        val budget = budgetNanos()

        val violations = mutableListOf<ValidationViolation>()
        val consistencyResult = checkConsistency(graph.getTriples(), startNanos = startNanos)
        var steps = 0L
        consistencyResult.inconsistencies.forEach { inconsistency ->
            if ((++steps and 1023L) == 0L) checkBudget(startNanos, budget, System::nanoTime)
            violations.add(
                ValidationViolation(
                    constraint = inconsistency.type.name,
                    resource = inconsistency.affectedResources.firstOrNull() ?: Iri("urn:kastor:unknown"),
                    message = inconsistency.description,
                    severity = inconsistency.severity
                )
            )
        }

        val validationTime = java.time.Duration.ofMillis(System.currentTimeMillis() - startTime)

        return ValidationReport(
            isValid = violations.isEmpty(),
            violations = violations,
            warnings = consistencyResult.warnings,
            statistics = ValidationStatistics(
                constraintsChecked = 1,
                violationsFound = violations.size,
                warningsFound = consistencyResult.warnings.size,
                validationTime = validationTime
            )
        )
    }

    /** [ReasonerConfig.timeout] in nanoseconds; one too long for a Long (about 292 years) means no time limit. */
    private fun budgetNanos(): Long = try { config.timeout.toNanos() } catch (_: ArithmeticException) { Long.MAX_VALUE }

    private fun checkBudget(start: Long, budget: Long, nanoTime: () -> Long) {
        // Elapsed time, not a deadline: now + budget would overflow for a long budget or a clock near its top.
        check(nanoTime() - start < budget && !Thread.currentThread().isInterrupted) { "Memory RDFS reasoning timed out or was cancelled" }
    }

    /**
     * Computes asserted ∪ entailed triples (fixpoint of the enabled RDFS rules), asserted triples first.
     *
     * Semi-naive evaluation: every triple (asserted or entailed) is joined exactly once, when it is taken from the
     * work queue, against the triples taken before it, through indexes that grow as triples are taken. Each rule is
     * joined from both of its premises, so every pair of premises meets when the later of the two is taken; the
     * result is the same fixpoint as re-applying all rules to all triples until nothing changes, without rescanning.
     *
     * [ReasonerConfig.timeout] is checked while the fixpoint is computed ([IllegalStateException] when exhausted; a
     * timeout too long to count in nanoseconds means no limit)
     * and [ReasonerConfig.materializationThreshold] bounds the number of entailed triples ([IllegalArgumentException]).
     */
    internal fun closure(
        asserted: Collection<RdfTriple>,
        nanoTime: () -> Long = System::nanoTime,
        startNanos: Long = nanoTime(),
    ): Set<RdfTriple> {
        val state = ClosureState(asserted, config, startNanos, budgetNanos(), nanoTime)
        state.checkBudget()
        while (true) {
            val t = state.nextTriple() ?: return state.all
            state.indexTriple(t)
            state.applySchemaRules(t)
            state.applyDataRules(t)
        }
    }

    private inner class ClosureState(
        asserted: Collection<RdfTriple>,
        private val config: ReasonerConfig,
        private val start: Long,
        private val budget: Long,
        private val nanoTime: () -> Long,
    ) {
        private val rules = config.enabledRules
        private val subClass = ReasoningRule.RDFS_SUBCLASS in rules
        private val subProperty = ReasoningRule.RDFS_SUBPROPERTY in rules
        private val domain = ReasoningRule.RDFS_DOMAIN in rules
        private val range = ReasoningRule.RDFS_RANGE in rules
        val all = LinkedHashSet(asserted)
        private val assertedCount = all.size
        private val queue = ArrayDeque<RdfTriple>(all)
        private var steps = 0L

        // Indexes over the triples taken from the queue so far.
        private val superClasses = HashMap<RdfTerm, MutableList<RdfTerm>>() // a -> b for (a subClassOf b)
        private val subClasses = HashMap<RdfTerm, MutableList<RdfTerm>>() // b -> a for (a subClassOf b)
        private val instances = HashMap<RdfTerm, MutableList<RdfResource>>() // c -> x for (x rdf:type c)
        private val superProperties = HashMap<RdfTerm, MutableList<RdfTerm>>() // p -> q for (p subPropertyOf q)
        private val subProperties = HashMap<RdfTerm, MutableList<RdfTerm>>() // q -> p for (p subPropertyOf q)
        private val domains = HashMap<RdfTerm, MutableList<RdfTerm>>() // p -> c for (p domain c)
        private val ranges = HashMap<RdfTerm, MutableList<RdfTerm>>() // p -> c for (p range c)
        private val byPredicate = HashMap<RdfTerm, MutableList<RdfTriple>>()

        fun checkBudget() = checkBudget(start, budget, nanoTime)

        fun nextTriple(): RdfTriple? {
            val triple = queue.removeFirstOrNull() ?: return null
            if ((++steps and 1023L) == 0L) checkBudget()
            return triple
        }

        private fun <V> MutableMap<RdfTerm, MutableList<V>>.add(key: RdfTerm, value: V) {
            getOrPut(key) { ArrayList() }.add(value)
        }

        // The cap and the time budget are checked as triples are produced, so no join can overshoot either.
        private fun emit(triple: RdfTriple) {
            if (!all.add(triple)) return
            require(all.size - assertedCount <= config.materializationThreshold) {
                "Inferred triples exceed materializationThreshold (${config.materializationThreshold})"
            }
            queue.addLast(triple)
            if ((++steps and 1023L) == 0L) checkBudget()
        }

        fun indexTriple(t: RdfTriple) {
            val s = t.subject
            val p = t.predicate
            val obj = t.obj
            // Index first, so that a triple also meets itself (e.g. `p subPropertyOf p` with rdfs7).
            byPredicate.add(p, t)
            when (p) {
                SUB_CLASS_OF -> { superClasses.add(s, obj); subClasses.add(obj, s) }
                SUB_PROPERTY_OF -> { superProperties.add(s, obj); subProperties.add(obj, s) }
                DOMAIN -> domains.add(s, obj)
                RANGE -> ranges.add(s, obj)
                TYPE -> if (obj is RdfResource) instances.add(obj, s)
            }
        }

        fun applySchemaRules(t: RdfTriple) {
            val s = t.subject
            val obj = t.obj
            // Emitting only queues triples; the indexes iterated here change only when a triple is taken.
            when (t.predicate) {
                SUB_CLASS_OF -> if (subClass) applySubClassRule(s, obj)
                SUB_PROPERTY_OF -> if (subProperty) applySubPropertyRule(s, obj)
                DOMAIN -> if (domain) byPredicate[s]?.forEach { u -> emit(RdfTriple(u.subject, TYPE, obj)) } // rdfs2
                RANGE -> if (range) byPredicate[s]?.forEach { u -> (u.obj as? RdfResource)?.let { y -> emit(RdfTriple(y, TYPE, obj)) } } // rdfs3
                TYPE -> if (subClass && obj is RdfResource) superClasses[obj]?.forEach { emit(RdfTriple(s, TYPE, it)) } // rdfs9
            }
        }

        private fun applySubClassRule(s: RdfResource, obj: RdfTerm) {
            if (obj is RdfResource) superClasses[obj]?.forEach { emit(RdfTriple(s, SUB_CLASS_OF, it)) } // rdfs11, left
            subClasses[s]?.forEach { a -> if (a is RdfResource) emit(RdfTriple(a, SUB_CLASS_OF, obj)) } // rdfs11, right
            instances[s]?.forEach { x -> emit(RdfTriple(x, TYPE, obj)) } // rdfs9, class premise
        }

        private fun applySubPropertyRule(s: RdfResource, obj: RdfTerm) {
            if (obj is RdfResource) superProperties[obj]?.forEach { emit(RdfTriple(s, SUB_PROPERTY_OF, it)) } // rdfs5, left
            subProperties[s]?.forEach { a -> if (a is RdfResource) emit(RdfTriple(a, SUB_PROPERTY_OF, obj)) } // rdfs5, right
            if (obj is Iri) byPredicate[s]?.forEach { u -> emit(RdfTriple(u.subject, obj, u.obj)) } // rdfs7, schema premise
        }

        fun applyDataRules(t: RdfTriple) {
            val s = t.subject
            val p = t.predicate
            val obj = t.obj
            // Every triple is also a data premise of rdfs7, rdfs2 and rdfs3.
            if (subProperty) {
                superProperties[p]?.forEach { q -> if (q is Iri) emit(RdfTriple(s, q, obj)) } // rdfs7
            }
            if (domain) {
                domains[p]?.forEach { c -> emit(RdfTriple(s, TYPE, c)) } // rdfs2
            }
            if (range && obj is RdfResource) {
                ranges[p]?.forEach { c -> emit(RdfTriple(obj, TYPE, c)) } // rdfs3
            }
        }
    }

    internal fun performClassification(
        triples: Collection<RdfTriple>,
        nanoTime: () -> Long = System::nanoTime,
        startNanos: Long = nanoTime(),
    ): ClassificationResult {
        val budget = budgetNanos()
        checkBudget(startNanos, budget, nanoTime)
        var steps = 0L
        val classHierarchy = mutableMapOf<Iri, MutableList<Iri>>()
        val instanceClassifications = mutableMapOf<Iri, MutableList<Iri>>()
        val propertyHierarchy = mutableMapOf<Iri, MutableList<Iri>>()

        for (triple in triples) {
            if ((++steps and 1023L) == 0L) checkBudget(startNanos, budget, nanoTime)
            val subject = triple.subject as? Iri ?: continue
            val obj = triple.obj as? Iri ?: continue
            when (triple.predicate) {
                SUB_CLASS_OF -> classHierarchy.getOrPut(subject) { ArrayList() }.add(obj)
                TYPE -> instanceClassifications.getOrPut(subject) { ArrayList() }.add(obj)
                SUB_PROPERTY_OF -> propertyHierarchy.getOrPut(subject) { ArrayList() }.add(obj)
            }
        }

        return ClassificationResult(
            classHierarchy = classHierarchy,
            instanceClassifications = instanceClassifications,
            propertyHierarchy = propertyHierarchy
        )
    }

    internal fun checkConsistency(
        triples: Collection<RdfTriple>,
        nanoTime: () -> Long = System::nanoTime,
        startNanos: Long = nanoTime(),
    ): ConsistencyResult {
        val budget = budgetNanos()
        checkBudget(startNanos, budget, nanoTime)
        var steps = 0L
        val inconsistencies = ArrayList<Inconsistency>()
        for (triple in triples) {
            if ((++steps and 1023L) == 0L) checkBudget(startNanos, budget, nanoTime)
            val literal = triple.obj as? Literal ?: continue
            if (literal is LangString || XsdLexicalForms.isWellTyped(literal.lexical, literal.datatype)) continue
            inconsistencies.add(
                Inconsistency(
                    type = InconsistencyType.DOMAIN_RANGE_VIOLATION,
                    description = "Ill-typed literal \"${literal.lexical}\" for datatype ${literal.datatype.value}",
                    affectedResources = listOf(triple.subject, literal),
                ),
            )
        }
        return ConsistencyResult(
            isConsistent = inconsistencies.isEmpty(),
            inconsistencies = inconsistencies,
            warnings = emptyList()
        )
    }

    private fun countType(triples: Collection<RdfTriple>, type: Iri): Int =
        triples.count { it.predicate == TYPE && it.obj == type }

    private companion object {
        val TYPE = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#type")
        val RDF_PROPERTY = Iri("http://www.w3.org/1999/02/22-rdf-syntax-ns#Property")
        val RDFS_CLASS = Iri("http://www.w3.org/2000/01/rdf-schema#Class")
        val SUB_CLASS_OF = Iri("http://www.w3.org/2000/01/rdf-schema#subClassOf")
        val SUB_PROPERTY_OF = Iri("http://www.w3.org/2000/01/rdf-schema#subPropertyOf")
        val DOMAIN = Iri("http://www.w3.org/2000/01/rdf-schema#domain")
        val RANGE = Iri("http://www.w3.org/2000/01/rdf-schema#range")
    }
}

/**
 * Lexical-space checks (XML Schema 1.1 Part 2) for the XSD datatypes the memory reasoner recognises: numbers (with
 * the value ranges of the integer types), booleans, dates and times, the Gregorian types and durations, by the shared
 * linear-time parser of `:rdf:core` (a year or a number of millions of digits costs linear time; no `BigInteger` is
 * built). Unknown datatypes are accepted.
 *
 * All recognised types have the `whiteSpace=collapse` facet, so leading and trailing XML whitespace is removed
 * before matching.
 */
internal object XsdLexicalForms {
    fun isWellTyped(lexical: String, datatype: Iri): Boolean =
        XsdLexical.isValid(datatype.value, XsdNumbers.trimXmlWhitespace(lexical)) ?: true
}
