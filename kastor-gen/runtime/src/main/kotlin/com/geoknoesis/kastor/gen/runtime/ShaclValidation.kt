// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm

public enum class ShaclSeverity {
    Violation,
    Warning,
    Info
}

/**
 * Represents a SHACL validation violation with structured information.
 * 
 * @property focusNode The resource that violated the constraint
 * @property shapeIri The IRI of the SHACL shape that was violated
 * @property constraintIri The IRI of the constraint component that failed (e.g., sh:minCount)
 * @property path The property path that was validated (null for node-level constraints)
 * @property actualValue The actual value that violated the constraint (if applicable)
 * @property expectedValue The expected value or constraint description (if applicable)
 * @property message Human-readable error message
 * @property severity The severity level of the violation
 */
public data class ShaclViolation(
    public val focusNode: RdfResource,
    public val shapeIri: Iri,
    public val constraintIri: Iri,
    public val path: Iri? = null,
    public val actualValue: RdfTerm? = null,
    public val expectedValue: RdfTerm? = null,
    public val message: String,
    public val severity: ShaclSeverity = ShaclSeverity.Violation
) {
    /** IRI string of [focusNode] when it is an [Iri], or `null` for a blank node (Java-friendly accessor). */
    public val focusNodeIri: String? get() = (focusNode as? Iri)?.value

    /** IRI string of [shapeIri] (Java-friendly accessor without inline-class mangling). */
    public val shapeIriValue: String get() = shapeIri.value

    /** IRI string of [constraintIri] (Java-friendly accessor without inline-class mangling). */
    public val constraintIriValue: String get() = constraintIri.value

    /** IRI string of [path], or `null` when absent (Java-friendly accessor without inline-class mangling). */
    public val pathIriValue: String? get() = path?.value

    public companion object {
        /**
         * Java-friendly factory constructing a [ShaclViolation] from plain [String] IRIs without `@JvmInline`
         * constructor mangling.
         */
        @JvmStatic
        @JvmOverloads
        public fun of(
            focusNode: RdfResource,
            shapeIri: String,
            constraintIri: String,
            message: String,
            pathIri: String? = null,
            actualValue: RdfTerm? = null,
            expectedValue: RdfTerm? = null,
            severity: ShaclSeverity = ShaclSeverity.Violation,
        ): ShaclViolation = ShaclViolation(
            focusNode = focusNode,
            shapeIri = Iri(shapeIri),
            constraintIri = Iri(constraintIri),
            path = pathIri?.let(::Iri),
            actualValue = actualValue,
            expectedValue = expectedValue,
            message = message,
            severity = severity,
        )

        /**
         * Java-friendly factory constructing a [ShaclViolation] whose focus node is an IRI given as a [String].
         */
        @JvmStatic
        @JvmOverloads
        public fun ofIri(
            focusNodeIri: String,
            shapeIri: String,
            constraintIri: String,
            message: String,
            pathIri: String? = null,
            actualValue: RdfTerm? = null,
            expectedValue: RdfTerm? = null,
            severity: ShaclSeverity = ShaclSeverity.Violation,
        ): ShaclViolation = of(
            focusNode = Iri(focusNodeIri),
            shapeIri = shapeIri,
            constraintIri = constraintIri,
            message = message,
            pathIri = pathIri,
            actualValue = actualValue,
            expectedValue = expectedValue,
            severity = severity,
        )
    }
}

public sealed interface ValidationResult {
    public data object Ok : ValidationResult
    public data class Violations(public val items: List<ShaclViolation>) : ValidationResult
}

/**
 * A SHACL validator for a focus node in a data graph.
 *
 * Validators may hold resources (an RDF4J repository, parsed shapes); callers that create one should close it
 * (`use { }`). The default [close] does nothing.
 */
public interface ValidationContext : AutoCloseable {
    public fun validate(data: RdfGraph, focus: RdfTerm): ValidationResult

    /**
     * Validates every node of [focuses] against one state of [data] and returns the result of each, in the order of
     * [focuses] (a node listed twice is validated once).
     *
     * Prefer this to calling [validate] in a loop: a validator that keeps its own copy of the data graph (the RDF4J
     * and Jena adapters) checks whether the graph changed once per call, and for a graph without a modification
     * stamp that check is a full read of the graph. `validateAll` reads such a graph once for all the nodes, where a
     * loop over N nodes reads it N times. All results describe the same content of the graph.
     *
     * The default implementation calls [validate] for each node.
     */
    public fun validateAll(data: RdfGraph, focuses: Collection<RdfTerm>): Map<RdfTerm, ValidationResult> {
        val results = LinkedHashMap<RdfTerm, ValidationResult>()
        for (focus in focuses) {
            if (focus !in results) results[focus] = validate(data, focus)
        }
        return results
    }

    /** Releases resources held by this validator. The default does nothing. */
    override fun close() {}
}

/**
 * Validates the nodes of [instances] (generated wrappers, or anything [RdfBacked]) with this validator, one
 * [ValidationContext.validateAll] call per data graph instead of one [ValidationContext.validate] call per instance,
 * so each graph is checked for changes (and, without a modification stamp, read) once. Returns the result of every
 * instance in the order of [instances].
 *
 * Instances are grouped by the graph object their handle refers to: materialize the instances of one graph from one
 * graph handle (`val graph = repository.getGraph(name)`) to get one group.
 */
public fun <T : RdfBacked> ValidationContext.validateAll(instances: Iterable<T>): List<Pair<T, ValidationResult>> {
    val all = instances.toList()
    val byGraph = java.util.IdentityHashMap<RdfGraph, MutableList<RdfTerm>>()
    all.forEach { byGraph.getOrPut(it.rdf.graph) { ArrayList() } += it.rdf.node }
    val results = java.util.IdentityHashMap<RdfGraph, Map<RdfTerm, ValidationResult>>()
    byGraph.forEach { (graph, nodes) -> results[graph] = validateAll(graph, nodes) }
    return all.map { it to results.getValue(it.rdf.graph).getValue(it.rdf.node) }
}

/**
 * Process-wide validators shared by generated wrappers, one per validator implementation.
 *
 * Wrappers generated with `ValidationMode.EXTERNAL` name a [ValidationContext] class with a no-argument constructor;
 * the class alone determines the shapes it validates against. Validators can be expensive (the RDF4J adapter keeps
 * in-memory copies of recently validated graphs, one store and lock per graph, so validations of different graphs
 * run concurrently), so all wrapper types that name the same class use one
 * instance obtained from [get] instead of one instance each.
 *
 * ## Lifecycle
 * A shared validator is created on first use and lives until [close] (for its class) or [closeAll] is called, which
 * closes it and removes it; the next [get] creates a fresh one. Call [closeAll] when the application (or a test, or a
 * reloadable module) shuts down to release the resources held by the validators. Do not close a shared validator
 * directly while wrappers may still use it.
 */
public object SharedValidators {
    private class Slot {
        val lock = java.util.concurrent.locks.ReentrantReadWriteLock()
        @Volatile var validator: ValidationContext? = null
    }

    /**
     * Per-class validator slots attached to the validator [Class] via [ClassValue], so holding a shared validator
     * never pins the class loader of a discarded/reloaded module.
     */
    private val slots = object : ClassValue<Slot>() {
        override fun computeValue(type: Class<*>): Slot = Slot()
    }

    /** Validator classes that currently have a live shared instance, weakly referenced (for [closeAll]). */
    private val activeTypes: MutableSet<Class<*>> =
        java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap<Class<*>, Boolean>()))

    /**
     * Borrows the shared validator of [type] under the slot's read lock and runs [action].
     * Preferred over [get] because callers cannot accidentally close the shared validator via `.use {}`,
     * and [close]/[closeAll] cleanly wait for in-flight actions to complete.
     */
    @JvmStatic
    public fun <V : ValidationContext, R> withShared(
        type: Class<V>,
        create: () -> V,
        action: (V) -> R,
    ): R {
        val slot = slots.get(type)
        val readLock = slot.lock.readLock()
        val writeLock = slot.lock.writeLock()
        while (true) {
            readLock.lock()
            val current = slot.validator
            if (current != null) {
                try {
                    @Suppress("UNCHECKED_CAST")
                    return action(current as V)
                } finally {
                    readLock.unlock()
                }
            }
            readLock.unlock()
            writeLock.lock()
            try {
                if (slot.validator == null) {
                    val created = create()
                    activeTypes.add(type)
                    slot.validator = created
                }
            } finally {
                writeLock.unlock()
            }
        }
    }

    /** The shared validator of [type], created with [create] on first use. */
    @JvmStatic
    public fun <V : ValidationContext> get(type: Class<V>, create: () -> V): V {
        val slot = slots.get(type)
        slot.validator?.let {
            @Suppress("UNCHECKED_CAST")
            return it as V
        }
        val writeLock = slot.lock.writeLock()
        writeLock.lock()
        try {
            slot.validator?.let {
                @Suppress("UNCHECKED_CAST")
                return it as V
            }
            val created = create()
            activeTypes.add(type)
            slot.validator = created
            return created
        } finally {
            writeLock.unlock()
        }
    }

    /**
     * Validates [focus] in [data] using the shared validator of [type], creating it with [create] on first use.
     * Holds the validator slot's read lock across [ValidationContext.validate] so concurrent validations run in
     * parallel while [close] / [closeAll] wait for in-flight validations to complete before closing the validator.
     */
    @JvmStatic
    public fun <V : ValidationContext> validate(
        type: Class<V>,
        data: RdfGraph,
        focus: RdfTerm,
        create: () -> V,
    ): ValidationResult {
        val slot = slots.get(type)
        val readLock = slot.lock.readLock()
        val writeLock = slot.lock.writeLock()
        while (true) {
            if (slot.validator == null) {
                writeLock.lock()
                try {
                    if (slot.validator == null) {
                        val created = create()
                        activeTypes.add(type)
                        slot.validator = created
                    }
                } finally {
                    writeLock.unlock()
                }
            }
            readLock.lock()
            try {
                val validator = slot.validator ?: continue
                return validator.validate(data, focus)
            } finally {
                readLock.unlock()
            }
        }
    }

    /** Closes and removes the shared validator of [type]; returns false when there was none. */
    @JvmStatic
    public fun close(type: Class<out ValidationContext>): Boolean {
        if (type !in activeTypes) return false
        val slot = slots.get(type)
        val writeLock = slot.lock.writeLock()
        writeLock.lock()
        try {
            val validator = slot.validator ?: return false
            slot.validator = null
            activeTypes.remove(type)
            validator.close()
            return true
        } finally {
            writeLock.unlock()
        }
    }

    /** Closes and removes every shared validator. A failure to close one does not prevent closing the others. */
    @JvmStatic
    public fun closeAll() {
        var failure: Exception? = null
        val snapshot = synchronized(activeTypes) { activeTypes.toList() }
        snapshot.forEach { type ->
            try {
                @Suppress("UNCHECKED_CAST")
                close(type as Class<out ValidationContext>)
            } catch (e: Exception) {
                failure?.addSuppressed(e) ?: run { failure = e }
            }
        }
        failure?.let { throw it }
    }
}

public class ValidationException(
    message: String,
    public val violations: List<ShaclViolation> = emptyList(),
    cause: Throwable? = null
) : RuntimeException(message, cause)

/**
 * Throws [ValidationException] when the result contains an `sh:Violation`. Results with severity `sh:Warning` or
 * `sh:Info` do not make data invalid (SHACL `sh:conforms` is still false, but they are advisory) and are ignored;
 * use the overload with a minimum severity to fail on them too.
 */
public fun ValidationResult.orThrow(): Unit = orThrow(ShaclSeverity.Violation)

/**
 * Throws [ValidationException] carrying the items at least as severe as [minimumSeverity]
 * (Violation > Warning > Info); does nothing when there are none.
 */
public fun ValidationResult.orThrow(minimumSeverity: ShaclSeverity) {
    if (this !is ValidationResult.Violations) return
    val failing = items.filter { it.severity.ordinal <= minimumSeverity.ordinal }
    if (failing.isEmpty()) return
    val message = failing.joinToString("; ") { it.message }
    throw ValidationException(message.ifBlank { "SHACL validation failed" }, failing)
}
