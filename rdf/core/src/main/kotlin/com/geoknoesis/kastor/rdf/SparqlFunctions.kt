// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Common contract for untrusted SPARQL queries (`SELECT`, `ASK`, `CONSTRUCT`, `DESCRIBE`) executed inside a
 * provider-enforced sandbox.
 *
 * A provider evaluates a [SandboxedSparqlQuery] only after parsing it with its own parser, refusing unallowlisted
 * `SERVICE` endpoints, `java:` / script / extension functions, property functions, and custom aggregates with
 * [IllegalArgumentException], and holding expression/path evaluation to strict resource bounds. A provider that
 * cannot inspect and enforce the sandbox locally (such as a remote SPARQL HTTP endpoint) refuses it with
 * [UnsupportedOperationException].
 */
public interface SandboxedSparqlQuery : SparqlQuery {
    /** Custom SPARQL functions visible exclusively to this query execution. */
    public val functions: SparqlFunctionLibrary

    /** Explicit immutable allowlist of concrete `SERVICE` endpoint IRIs permitted for this execution (empty by default). */
    public val allowedServiceEndpoints: Set<String>
}

private fun validateAllowedServiceEndpoints(allowedServiceEndpoints: Set<String>): Set<String> =
    java.util.Collections.unmodifiableSet(
        LinkedHashSet<String>(allowedServiceEndpoints.size).apply {
            for (endpoint in allowedServiceEndpoints) {
                require(endpoint.isNotBlank() && isValidIri(endpoint)) {
                    "Allowed SERVICE endpoint must be a valid non-blank IRI: '$endpoint'"
                }
                add(endpoint)
            }
        }
    )

/**
 * A SELECT query whose text comes from an untrusted source, such as a SHACL shapes graph or an LLM/lens query. A
 * provider evaluates it only after parsing it with the parser that executes it, and refuses it with
 * [IllegalArgumentException] when the parsed query would contact an unallowlisted service (`SERVICE`) or load code by
 * name (Jena's `java:` functions and property functions). A provider that cannot check the query itself, such as a remote
 * endpoint, refuses it with [UnsupportedOperationException].
 *
 * [functions] are custom SPARQL functions that are visible to this one execution only; a provider never registers
 * them globally. The same refusal of `SERVICE` and `java:` code applies to every query a function body runs.
 *
 * [allowedServiceEndpoints] is an optional explicit allowlist of concrete `SERVICE` endpoint IRIs permitted for this
 * single query execution (empty by default, denying all `SERVICE` clauses). Even when allowlisted `SERVICE` endpoints
 * are configured, every other sandbox guard (function allowlist, `java:`/script refusal, property-function refusal,
 * RE2/J regex bounds, path limits, and execution deadlines) remains strictly enforced.
 *
 * Two queries are equal when their [sparql] and [allowedServiceEndpoints] are equal and their [functions] are the same
 * library instance.
 */
public class SandboxedSelectQuery public constructor(
    public override val sparql: String,
    public override val functions: SparqlFunctionLibrary,
    /**
     * How [sparql] was written from a template, so that a provider may parse the template once for many executions
     * (see [SparqlIriSubstitution]); null when the text was not, or the provider is to parse it. Not part of equality:
     * it does not change what the query means.
     */
    public val substitution: SparqlIriSubstitution?,
    allowedServiceEndpoints: Set<String> = emptySet(),
) : SparqlSelect, SandboxedSparqlQuery {
    /** Explicit immutable allowlist of concrete `SERVICE` endpoint IRIs permitted for this execution (empty by default). */
    public override val allowedServiceEndpoints: Set<String> = validateAllowedServiceEndpoints(allowedServiceEndpoints)

    public constructor(
        sparql: String,
        functions: SparqlFunctionLibrary,
        substitution: SparqlIriSubstitution?,
    ) : this(sparql, functions, substitution, emptySet())

    @JvmOverloads
    public constructor(
        sparql: String,
        functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
    ) : this(sparql, functions, null, emptySet())

    public override fun equals(other: Any?): Boolean =
        other is SandboxedSelectQuery &&
            sparql == other.sparql &&
            functions === other.functions &&
            allowedServiceEndpoints == other.allowedServiceEndpoints

    public override fun hashCode(): Int {
        var result = sparql.hashCode()
        result = 31 * result + System.identityHashCode(functions)
        result = 31 * result + allowedServiceEndpoints.hashCode()
        return result
    }

    public override fun toString(): String = "SandboxedSelectQuery(sparql=$sparql)"

    public companion object {
        /**
         * Creates a [SandboxedSelectQuery] that permits `SERVICE` clauses targeting only [allowedServiceEndpoints]
         * while keeping all other sandbox guarantees strictly enforced.
         */
        @JvmStatic
        @JvmOverloads
        public fun withAllowedServiceEndpoints(
            sparql: String,
            allowedServiceEndpoints: Set<String>,
            functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
        ): SandboxedSelectQuery = SandboxedSelectQuery(sparql, functions, null, allowedServiceEndpoints)
    }
}

/**
 * An untrusted SPARQL `ASK` query executed under the full provider-level sandbox (see [SandboxedSparqlQuery]).
 */
public class SandboxedAskQuery @JvmOverloads public constructor(
    public override val sparql: String,
    public override val functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
    allowedServiceEndpoints: Set<String> = emptySet(),
) : SparqlAsk, SandboxedSparqlQuery {
    public override val allowedServiceEndpoints: Set<String> = validateAllowedServiceEndpoints(allowedServiceEndpoints)

    public override fun equals(other: Any?): Boolean =
        other is SandboxedAskQuery &&
            sparql == other.sparql &&
            functions === other.functions &&
            allowedServiceEndpoints == other.allowedServiceEndpoints

    public override fun hashCode(): Int {
        var result = sparql.hashCode()
        result = 31 * result + System.identityHashCode(functions)
        result = 31 * result + allowedServiceEndpoints.hashCode()
        return result
    }

    public override fun toString(): String = "SandboxedAskQuery(sparql=$sparql)"

    public companion object {
        /** Creates a [SandboxedAskQuery] permitting `SERVICE` clauses targeting only [allowedServiceEndpoints]. */
        @JvmStatic
        @JvmOverloads
        public fun withAllowedServiceEndpoints(
            sparql: String,
            allowedServiceEndpoints: Set<String>,
            functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
        ): SandboxedAskQuery = SandboxedAskQuery(sparql, functions, allowedServiceEndpoints)
    }
}

/**
 * An untrusted SPARQL `CONSTRUCT` query executed under the full provider-level sandbox (see [SandboxedSparqlQuery]).
 */
public class SandboxedConstructQuery @JvmOverloads public constructor(
    public override val sparql: String,
    public override val functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
    allowedServiceEndpoints: Set<String> = emptySet(),
) : SparqlConstruct, SandboxedSparqlQuery {
    public override val allowedServiceEndpoints: Set<String> = validateAllowedServiceEndpoints(allowedServiceEndpoints)

    public override fun equals(other: Any?): Boolean =
        other is SandboxedConstructQuery &&
            sparql == other.sparql &&
            functions === other.functions &&
            allowedServiceEndpoints == other.allowedServiceEndpoints

    public override fun hashCode(): Int {
        var result = sparql.hashCode()
        result = 31 * result + System.identityHashCode(functions)
        result = 31 * result + allowedServiceEndpoints.hashCode()
        return result
    }

    public override fun toString(): String = "SandboxedConstructQuery(sparql=$sparql)"

    public companion object {
        /** Creates a [SandboxedConstructQuery] permitting `SERVICE` clauses targeting only [allowedServiceEndpoints]. */
        @JvmStatic
        @JvmOverloads
        public fun withAllowedServiceEndpoints(
            sparql: String,
            allowedServiceEndpoints: Set<String>,
            functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
        ): SandboxedConstructQuery = SandboxedConstructQuery(sparql, functions, allowedServiceEndpoints)
    }
}

/**
 * An untrusted SPARQL `DESCRIBE` query executed under the full provider-level sandbox (see [SandboxedSparqlQuery]).
 */
public class SandboxedDescribeQuery @JvmOverloads public constructor(
    public override val sparql: String,
    public override val functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
    allowedServiceEndpoints: Set<String> = emptySet(),
) : SparqlDescribe, SandboxedSparqlQuery {
    public override val allowedServiceEndpoints: Set<String> = validateAllowedServiceEndpoints(allowedServiceEndpoints)

    public override fun equals(other: Any?): Boolean =
        other is SandboxedDescribeQuery &&
            sparql == other.sparql &&
            functions === other.functions &&
            allowedServiceEndpoints == other.allowedServiceEndpoints

    public override fun hashCode(): Int {
        var result = sparql.hashCode()
        result = 31 * result + System.identityHashCode(functions)
        result = 31 * result + allowedServiceEndpoints.hashCode()
        return result
    }

    public override fun toString(): String = "SandboxedDescribeQuery(sparql=$sparql)"

    public companion object {
        /** Creates a [SandboxedDescribeQuery] permitting `SERVICE` clauses targeting only [allowedServiceEndpoints]. */
        @JvmStatic
        @JvmOverloads
        public fun withAllowedServiceEndpoints(
            sparql: String,
            allowedServiceEndpoints: Set<String>,
            functions: SparqlFunctionLibrary = SparqlFunctionLibrary.EMPTY,
        ): SandboxedDescribeQuery = SandboxedDescribeQuery(sparql, functions, allowedServiceEndpoints)
    }
}

/**
 * How the text of a [SandboxedSelectQuery] was written: [template] with each variable named in [iris] (written there
 * as `?name` or `$name`) replaced by that IRI, written `<iri>`, as a SHACL engine pre-binds the focus node of a
 * constraint query. Many executions that differ only in these IRIs then share one template, which a provider may parse
 * once and run with the IRIs substituted into the parsed query (SPARQL syntactic substitution), instead of parsing
 * every text.
 *
 * A provider that uses it holds the substituted query to every check it applies to a parsed text, never changes the
 * parsed template, and parses the text instead whenever substituting might not give the query the text denotes (an
 * IRI its parser would resolve or refuse, say). A provider that ignores it parses the text. The caller guarantees that
 * the text is the template with the IRIs written in; with one that is not, a provider may run either.
 */
public class SparqlIriSubstitution(public val template: String, iris: Map<String, Iri>) {
    /** The IRI of each substituted variable, by variable name (a private copy). */
    public val iris: Map<String, Iri> = LinkedHashMap(iris)

    public override fun equals(other: Any?): Boolean = other is SparqlIriSubstitution && template == other.template && iris == other.iris

    public override fun hashCode(): Int = 31 * template.hashCode() + iris.hashCode()

    public override fun toString(): String = "SparqlIriSubstitution(template=$template, iris=$iris)"
}

/**
 * Custom functions visible to one sandboxed query and to every query its function bodies run.
 *
 * Not to be confused with [SparqlExtensionFunction] and the SPARQL DSL's `SparqlExtensionFunctionRegistry`: those
 * describe functions an engine already has (metadata for service descriptions and the DSL), are global, and are never
 * executed by Kastor. A [SparqlFunction] is executable, and exists only for the query that carries its library.
 */
public fun interface SparqlFunctionLibrary {
    /** The custom function with [iri], or null when this library has none. */
    public fun function(iri: String): SparqlFunction?

    public companion object {
        /** A library without functions. */
        @JvmField
        public val EMPTY: SparqlFunctionLibrary = SparqlFunctionLibrary { null }

        /** A library of [functions]; when several have the same IRI, the later one replaces the earlier ones. */
        @JvmStatic
        public fun of(functions: Collection<SparqlFunction>): SparqlFunctionLibrary {
            val byIri = LinkedHashMap<String, SparqlFunction>()
            functions.forEach { byIri[it.iri] = it }
            return SparqlFunctionLibrary { byIri[it] }
        }
    }
}

/**
 * A custom SPARQL function (SHACL 1.2 SPARQL Extensions, section 7).
 *
 * Per section 7.3, a provider ignores a custom function whose IRI is already a built-in or other non-custom function
 * ("SPARQL engines MUST ignore the attempt to redefine it"), and it never modifies registered functions while a query
 * runs.
 */
public class SparqlFunction(
    public val iri: String,
    optional: List<Boolean>,
    /** Returns the single result node, or null for an error. Never called with a blank node argument. */
    public val body: (SparqlFunctionCall) -> RdfTerm?,
) {
    /** One entry per declared parameter, in argument order: true when the parameter is optional (a private copy). */
    public val optional: List<Boolean> = optional.toList()

    /**
     * Provider helper (a provider calls it before [SparqlFunction.body]; applications do not need it).
     *
     * The arguments a provider passes to [SparqlFunction.body]: [evaluated] holds one entry per actual argument
     * (null = evaluation error).
     *
     * Section 7.3: "Where the evaluation has caused an error, the result of the SPARQL function call is also an error,
     * unless the corresponding sh:parameter for the argument has sh:optional true. In that case, the argument will be
     * unbound in the scope." and "blank nodes cannot be passed as arguments ... an argument that evaluates to a blank
     * node leads to an evaluation failure and thus an error."
     *
     * Returns null when the call is an error: more arguments than parameters; an error, a missing argument or a blank
     * node for a non-optional parameter. Optional parameters with an error, a blank node or no argument become null.
     */
    public fun bindArguments(evaluated: List<RdfTerm?>): List<RdfTerm?>? {
        if (evaluated.size > optional.size) return null
        return optional.mapIndexed { i, isOptional ->
            val arg = evaluated.getOrNull(i)?.takeUnless { it is BlankNode }
            if (arg == null && !isOptional) return null
            arg
        }
    }

    public companion object {
        /**
         * The deepest nesting of function calls a provider evaluates; a deeper call is an error, so recursion
         * terminates.
         */
        public const val MAX_FUNCTION_DEPTH: Int = 16
    }
}

/** The context a [SparqlFunction.body] runs in. */
public interface SparqlFunctionCall {
    /** Evaluated arguments, one per declared parameter; null for an unbound optional argument. */
    public val arguments: List<RdfTerm?>

    /**
     * Runs [query] on the dataset of the calling query, within its remaining time, one nesting level deeper than the
     * calling query. The nested query sees exactly its own [SandboxedSelectQuery.functions]; there is no implicit
     * inheritance from the calling query. A call deeper than [SparqlFunction.MAX_FUNCTION_DEPTH] is an error.
     */
    public fun <T> select(query: SandboxedSelectQuery, bindings: Map<String, RdfTerm>, consume: (Sequence<BindingSet>) -> T): T
}
