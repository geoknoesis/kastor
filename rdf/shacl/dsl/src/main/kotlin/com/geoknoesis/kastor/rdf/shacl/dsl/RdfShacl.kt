// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.dsl

import com.geoknoesis.kastor.rdf.MutableRdfGraph
import com.geoknoesis.kastor.rdf.Rdf

/**
 * Build a SHACL shapes graph using the same entry style as [Rdf.graph].
 *
 * Requires the **`rdf-shacl-dsl`** artifact on the classpath (Gradle **`:rdf:shacl-dsl`**;
 * pulls **`sparql-lang`** for SPARQL-shaped constraints).
 */
public fun Rdf.shacl(configure: ShaclDsl.() -> Unit): MutableRdfGraph {
    val dsl = ShaclDsl().apply(configure)
    return dsl.build()
}
