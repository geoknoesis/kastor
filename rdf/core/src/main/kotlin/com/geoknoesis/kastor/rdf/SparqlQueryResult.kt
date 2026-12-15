// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import com.geoknoesis.kastor.rdf.xsd.XsdNumbers

/** Parses the `xsd:double` lexical space (with `INF`, `+INF`, `-INF`, `NaN`); returns null for anything outside it. */
private fun parseXsdDouble(lexical: String): Double? = XsdNumbers.parseFloating(lexical)?.toDouble()

/**
 * Result of a SPARQL SELECT query.
 *
 * Implements [AutoCloseable] so provider-backed streaming results can release cursors and connections
 * deterministically via `use` (Kotlin) or try-with-resources (Java). Closing is idempotent.
 */
public interface SparqlQueryResult : Iterable<BindingSet>, AutoCloseable {
    
    /**
     * Get the number of result rows.
     */
    public fun count(): Int
    
    /**
     * Get the first result row, or null if empty.
     */
    public fun first(): BindingSet?
    
    /**
     * Get all result rows as a list.
     */
    public fun toList(): List<BindingSet>
    
    /**
     * Get result rows as a sequence for streaming.
     */
    public fun asSequence(): Sequence<BindingSet>

    /** Release any underlying provider cursor or stream resources. */
    public override fun close(): Unit = Unit
}

/**
 * Simple in-memory SPARQL query result backed by a list.
 */
public class ListSparqlQueryResult(private val rows: List<BindingSet>) : SparqlQueryResult {
    public override fun iterator(): Iterator<BindingSet> = rows.iterator()
    public override fun count(): Int = rows.size
    public override fun first(): BindingSet? = rows.firstOrNull()
    public override fun toList(): List<BindingSet> = rows.toList()
    public override fun asSequence(): Sequence<BindingSet> = rows.asSequence()
}

/**
 * Binding set backed by a map of variable -> term.
 */
public class MapBindingSet(private val values: Map<String, RdfTerm>) : BindingSet {
    public override fun get(variable: String): RdfTerm? = values[variable]
    public override fun getVariableNames(): Set<String> = values.keys
    public override fun hasBinding(variable: String): Boolean = values.containsKey(variable)
}

/**
 * A single row from a SPARQL SELECT query result.
 */
public interface BindingSet {
    
    /**
     * Get the value for a variable. Supports Kotlin index syntax (`row["name"]`).
     */
    public operator fun get(variable: String): RdfTerm?
    
    /**
     * Get all variable names in this binding set.
     */
    public fun getVariableNames(): Set<String>
    
    /**
     * Check if a variable is bound.
     */
    public fun hasBinding(variable: String): Boolean
    
    /**
     * Get a string value for a variable.
     */
    public fun getString(variable: String): String? = (get(variable) as? Literal)?.lexical
    
    /**
     * Get an integer value for a variable.
     */
    public fun getInt(variable: String): Int? = getString(variable)?.let { XsdNumbers.parseInteger(it)?.toIntOrNull() }
    
    /**
     * Get a double value for a variable.
     *
     * Accepts the `xsd:double` lexical space: decimal/scientific notation plus `INF`, `+INF`,
     * `-INF` and `NaN`. Java-only spellings such as `Infinity`, hex floats or `1d` return null.
     */
    public fun getDouble(variable: String): Double? = getString(variable)?.let(::parseXsdDouble)

    /**
     * Get a boolean value for a variable.
     *
     * Accepts the `xsd:boolean` lexical space, which is case-sensitive: `"true"` / `"1"` and
     * `"false"` / `"0"`. Any other lexical form returns null.
     */
    public fun getBoolean(variable: String): Boolean? = when (getString(variable)) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
    
    /**
     * Get a string value for a variable, or return the default if not bound.
     * 
     * @param variable The variable name
     * @param default The default value to return if the variable is not bound
     * @return The string value or the default
     */
    public fun getStringOr(variable: String, default: String): String = getString(variable) ?: default
    
    /**
     * Get an integer value for a variable, or return the default if not bound.
     * 
     * @param variable The variable name
     * @param default The default value to return if the variable is not bound
     * @return The integer value or the default
     */
    public fun getIntOr(variable: String, default: Int): Int = getInt(variable) ?: default
    
    /**
     * Get a double value for a variable, or return the default if not bound.
     * 
     * @param variable The variable name
     * @param default The default value to return if the variable is not bound
     * @return The double value or the default
     */
    public fun getDoubleOr(variable: String, default: Double): Double = getDouble(variable) ?: default
    
    /**
     * Get a boolean value for a variable, or return the default if not bound.
     * 
     * @param variable The variable name
     * @param default The default value to return if the variable is not bound
     * @return The boolean value or the default
     */
    public fun getBooleanOr(variable: String, default: Boolean): Boolean = getBoolean(variable) ?: default
    
    /**
     * Get a string value for a variable, or throw an exception if not bound.
     * 
     * @param variable The variable name
     * @return The string value
     * @throws IllegalArgumentException if the variable is not bound
     */
    public fun getStringOrThrow(variable: String): String = 
        getString(variable) ?: throw IllegalArgumentException("Variable '$variable' is not bound")
    
    /**
     * Get an integer value for a variable, or throw an exception if not bound.
     * 
     * @param variable The variable name
     * @return The integer value
     * @throws IllegalArgumentException if the variable is not bound or cannot be converted to Int
     */
    public fun getIntOrThrow(variable: String): Int = 
        getInt(variable) ?: throw IllegalArgumentException("Variable '$variable' is not bound or cannot be converted to Int")
}
