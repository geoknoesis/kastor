// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * Kastor identifiers for standard SPARQL 1.2 built-in functions in the Kastor namespace
 * (`https://kastor.geoknoesis.com/ns/sparql#`).
 *
 * SPARQL 1.2 invokes built-in functions by keyword rather than dereferenceable W3C IRIs.
 * Keeping these identifiers in Kastor's own namespace avoids squatting on `http://www.w3.org/ns/sparql#`;
 * for standard service descriptions, use the W3C SPARQL Service Description (`sd:`) vocabulary.
 */
public object SPARQL12 : Vocabulary {
    public override val namespace: String = "https://kastor.geoknoesis.com/ns/sparql#"
    public override val prefix: String = "ksparql"

    // Triple-term functions (SPARQL 1.2 built-ins)
    public val TRIPLE: Iri by lazy { term("TRIPLE") }
    public val isTRIPLE: Iri by lazy { term("isTRIPLE") }
    public val SUBJECT: Iri by lazy { term("SUBJECT") }
    public val PREDICATE: Iri by lazy { term("PREDICATE") }
    public val OBJECT: Iri by lazy { term("OBJECT") }

    // String & URI functions
    public val encodeForUri: Iri by lazy { term("encodeForUri") }

    // Language and direction functions (SPARQL 1.2 built-ins)
    public val LANGDIR: Iri by lazy { term("LANGDIR") }
    public val hasLANG: Iri by lazy { term("hasLANG") }
    public val hasLANGDIR: Iri by lazy { term("hasLANGDIR") }
    public val STRLANGDIR: Iri by lazy { term("STRLANGDIR") }

    // Date/time & random functions
    public val now: Iri by lazy { term("now") }
    public val timezone: Iri by lazy { term("timezone") }
    public val tz: Iri by lazy { term("tz") }
    public val rand: Iri by lazy { term("rand") }
}
