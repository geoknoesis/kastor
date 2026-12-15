// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.examples

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.XSD

fun main() {
    println("=== Explicit QName & IRI Resolution Example ===\n")

    Rdf.memory().use { repo ->
        repo.add {
            prefixes {
                put("foaf", FOAF.namespace)
                put("rdfs", "http://www.w3.org/2000/01/rdf-schema#")
                put("schema", "http://schema.org/")
            }

            val person = iri("http://example.org/person")

            // 1. Explicit QName resolution with qname(...) -> Iri
            person - qname("foaf:knows") - iri("http://example.org/bob")
            person - RDF.type - qname("foaf:Person")
            person `is` qname("foaf:Agent")

            // 2. Full IRIs via iri(...) / Iri(...)
            person - qname("foaf:homepage") - iri("http://example.org/profile")
            person - qname("schema:url") - iri("https://example.org/website")

            // 3. Strings are always string literals (even if they contain ':')
            person - qname("foaf:name") - "Alice"
            person - qname("foaf:age") - 30
            person - qname("foaf:note") - "literal:not-an-iri"

            // 4. Bracket and natural-language DSL styles
            person[qname("foaf:nick")] = "ally"
            person has qname("schema:worksFor") with iri("http://example.org/company")

            // 5. Language-tagged and typed literals
            val person2 = iri("http://example.org/person2")
            person2 - FOAF.name - lang("Alice", "en")
            person2 - FOAF.age - Literal("30", XSD.integer)
        }

        println("Total triples created: ${repo.defaultGraph.size()}")
        repo.defaultGraph.getTriples().forEach { triple ->
            println("  ${triple.subject}  ${triple.predicate}  ${triple.obj}")
        }
    }
}
