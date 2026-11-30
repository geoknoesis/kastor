// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.SparqlExtensionFunction

/**
 * Registry for SPARQL extension functions.
 *
 * Thread-safe. The SPARQL 1.2 built-ins from [Sparql12BuiltInFunctions] are
 * registered when the registry is first used, so lookups never depend on
 * whether some other code happened to touch [Sparql12BuiltInFunctions] first.
 * Listings are snapshots in registration order.
 *
 * The registry holds metadata ([SparqlExtensionFunction]) about functions engines provide; registering one does not
 * make any engine execute it. Custom functions that run for one query are a
 * [com.geoknoesis.kastor.rdf.SparqlFunctionLibrary] carried by a [com.geoknoesis.kastor.rdf.SandboxedSelectQuery].
 */
public object SparqlExtensionFunctionRegistry {

    private val lock = Any()
    private val functions = LinkedHashMap<String, SparqlExtensionFunction>()

    init {
        Sparql12BuiltInFunctions.functions.forEach { functions[it.iri] = it }
    }

    /**
     * Register a SPARQL extension function. A function with the same IRI is replaced.
     */
    @JvmStatic
    public fun register(function: SparqlExtensionFunction): Unit {
        synchronized(lock) { functions[function.iri] = function }
    }

    /**
     * Get all registered functions.
     */
    @JvmStatic
    public fun getAllFunctions(): List<SparqlExtensionFunction> = snapshot()

    /**
     * Get function by IRI.
     */
    @JvmStatic
    public fun getFunction(iri: String): SparqlExtensionFunction? = synchronized(lock) { functions[iri] }

    /**
     * Get functions by name.
     */
    @JvmStatic
    public fun getFunctionsByName(name: String): List<SparqlExtensionFunction> {
        return snapshot().filter { it.name.equals(name, ignoreCase = true) }
    }

    /**
     * Check if a function is registered.
     */
    @JvmStatic
    public fun isRegistered(iri: String): Boolean = synchronized(lock) { functions.containsKey(iri) }

    /**
     * Get built-in functions only.
     */
    @JvmStatic
    public fun getBuiltInFunctions(): List<SparqlExtensionFunction> {
        return snapshot().filter { it.isBuiltIn }
    }

    /**
     * Get custom functions only.
     */
    @JvmStatic
    public fun getCustomFunctions(): List<SparqlExtensionFunction> {
        return snapshot().filter { !it.isBuiltIn }
    }

    private fun snapshot(): List<SparqlExtensionFunction> = synchronized(lock) { functions.values.toList() }
}
