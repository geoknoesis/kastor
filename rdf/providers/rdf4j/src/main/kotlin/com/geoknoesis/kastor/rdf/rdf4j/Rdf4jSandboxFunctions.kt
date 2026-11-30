// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import org.eclipse.rdf4j.model.vocabulary.FN
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.RSX
import org.eclipse.rdf4j.model.vocabulary.XSD
import org.eclipse.rdf4j.query.algebra.evaluation.function.FunctionRegistry
import org.eclipse.rdf4j.sail.shacl.ShaclSail
import java.net.URL

/**
 * The functions of RDF4J's global [FunctionRegistry] that a sandboxed query may call: RDF4J's own implementations of
 * the SPARQL built-ins and XSD casts, never a function that other code (an application, a library on the classpath)
 * registered, which may have side effects or be unbounded.
 *
 * A registered function counts as standard ONLY when:
 * 1. Its IRI is in the explicit allowlist of standard SPARQL/XPath/XSD/RDF built-in IRIs ([STANDARD_IRIS]) or
 *    `ShaclSail`'s pure helper IRIs ([SHACL_HELPER_IRIS]);
 * 2. Its implementation class resides in RDF4J's expected package; and
 * 3. Its [java.security.CodeSource] location matches the expected RDF4J jar (or when the JVM provides no code-source
 *    location for the registry jar itself, matches its class loader — never allowing a `null` code source to bypass
 *    verification when the registry jar has a known location).
 */
internal object Rdf4jSandboxFunctions {

    private const val BUILT_INS = "org.eclipse.rdf4j.query.algebra.evaluation.function."
    private const val SHACL_PACKAGE = "org.eclipse.rdf4j.sail.shacl"

    /** The packages of RDF4J's SPARQL built-in function implementations. */
    private val STANDARD_PACKAGES: Set<String> =
        listOf("datetime", "hash", "numeric", "rdfterm", "string", "xsd", "triple").map { BUILT_INS + it }.toSet()

    /** Explicit allowlist of standard SPARQL/XPath/XSD/RDF built-in function IRIs registered by RDF4J. */
    internal val STANDARD_IRIS: Set<String> = setOf(
        // datetime
        FN.DAY_FROM_DATETIME.stringValue(),
        FN.HOURS_FROM_DATETIME.stringValue(),
        FN.MINUTES_FROM_DATETIME.stringValue(),
        FN.MONTH_FROM_DATETIME.stringValue(),
        "NOW",
        FN.SECONDS_FROM_DATETIME.stringValue(),
        FN.TIMEZONE_FROM_DATETIME.stringValue(),
        "TZ",
        FN.YEAR_FROM_DATETIME.stringValue(),
        // hash
        "MD5", "SHA1", "SHA256", "SHA384", "SHA512",
        // numeric
        FN.NUMERIC_ABS.stringValue(),
        FN.NUMERIC_CEIL.stringValue(),
        FN.NUMERIC_FLOOR.stringValue(),
        "RAND",
        FN.NUMERIC_ROUND.stringValue(),
        // rdfterm
        "STRDT", "STRLANG", "UUID", "STRUUID",
        // string
        FN.CONCAT.stringValue(),
        FN.CONTAINS.stringValue(),
        FN.ENCODE_FOR_URI.stringValue(),
        FN.LOWER_CASE.stringValue(),
        FN.REPLACE.stringValue(),
        FN.SUBSTRING_AFTER.stringValue(),
        FN.SUBSTRING_BEFORE.stringValue(),
        FN.ENDS_WITH.stringValue(),
        FN.STRING_LENGTH.stringValue(),
        FN.STARTS_WITH.stringValue(),
        FN.SUBSTRING.stringValue(),
        FN.UPPER_CASE.stringValue(),
        // xsd casts
        XSD.BOOLEAN.stringValue(),
        XSD.BYTE.stringValue(),
        XSD.DATE.stringValue(),
        XSD.DATETIME.stringValue(),
        XSD.DECIMAL.stringValue(),
        XSD.DOUBLE.stringValue(),
        XSD.FLOAT.stringValue(),
        XSD.INT.stringValue(),
        XSD.INTEGER.stringValue(),
        XSD.LONG.stringValue(),
        XSD.NEGATIVE_INTEGER.stringValue(),
        XSD.NON_NEGATIVE_INTEGER.stringValue(),
        XSD.NON_POSITIVE_INTEGER.stringValue(),
        XSD.POSITIVE_INTEGER.stringValue(),
        XSD.SHORT.stringValue(),
        XSD.STRING.stringValue(),
        XSD.UNSIGNED_BYTE.stringValue(),
        XSD.UNSIGNED_INT.stringValue(),
        XSD.UNSIGNED_LONG.stringValue(),
        XSD.UNSIGNED_SHORT.stringValue(),
        // triple terms
        "http://www.w3.org/1999/02/22-rdf-syntax-ns#isTriple",
        RDF.STATEMENT.stringValue(),
        RDF.SUBJECT.stringValue(),
        RDF.PREDICATE.stringValue(),
        RDF.OBJECT.stringValue(),
    )

    /** Explicit allowlist of pure helpers registered by RDF4J's `ShaclSail` for its generated queries. */
    internal val SHACL_HELPER_IRIS: Set<String> = setOf(
        RSX.valueConformsToXsdDatatypeFunction.stringValue(),
    )

    private val REGISTRY_SOURCE: URL? = FunctionRegistry::class.java.protectionDomain?.codeSource?.location
    private val SHACL_SOURCE: URL? = ShaclSail::class.java.protectionDomain?.codeSource?.location

    /**
     * Whether a sandboxed query may call the function that RDF4J's registry holds for [iri]: one of RDF4J's built-ins,
     * or one of the pure helpers `ShaclSail` registers for the queries it generates.
     */
    fun isStandard(iri: String): Boolean {
        val function = FunctionRegistry.getInstance().get(iri).orElse(null) ?: return false
        val type = function.javaClass
        return isAllowed(iri, type, type.protectionDomain?.codeSource?.location)
    }

    internal fun isAllowed(
        iri: String,
        type: Class<*>,
        source: URL?,
        registrySource: URL? = REGISTRY_SOURCE,
        shaclSource: URL? = SHACL_SOURCE,
    ): Boolean {
        if (iri in STANDARD_IRIS && type.packageName in STANDARD_PACKAGES) {
            return if (registrySource != null) {
                source != null && source == registrySource
            } else {
                source == null && type.classLoader === FunctionRegistry::class.java.classLoader
            }
        }
        if (iri in SHACL_HELPER_IRIS && type.packageName.startsWith(SHACL_PACKAGE)) {
            return if (shaclSource != null) {
                source != null && source == shaclSource
            } else {
                source == null && type.classLoader === ShaclSail::class.java.classLoader
            }
        }
        return false
    }
}
