// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.dsl

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFS
import com.geoknoesis.kastor.rdf.vocab.OWL
import com.geoknoesis.kastor.rdf.vocab.SHACL
import com.geoknoesis.kastor.rdf.vocab.BFO
import com.geoknoesis.kastor.rdf.vocab.DCAT
import com.geoknoesis.kastor.rdf.vocab.GEO
import com.geoknoesis.kastor.rdf.vocab.PROV
import com.geoknoesis.kastor.rdf.vocab.SKOS
import com.geoknoesis.kastor.rdf.vocab.TIME
import com.geoknoesis.kastor.rdf.vocab.VOID
import com.geoknoesis.kastor.rdf.vocab.XSD
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*

/**
 * Test built-in prefixes for common vocabularies.
 */
class BuiltInPrefixesTest {

    @Test
    fun `built-in prefixes work in repository DSL`() {
        val repo = Rdf.memory()
        
        repo.add {
            // No need to declare common prefixes - they're built-in!
            val person = Iri("http://example.org/person")
            
            // RDF vocabulary
            person - RDF.type - qname("rdfs:Class")
            person[RDF.type] = qname("rdf:Statement")
            
            // RDFS vocabulary
            person - qname("rdfs:label") - "Person Class"
            person - qname("rdfs:comment") - "A person in our system"
            person - qname("rdfs:subClassOf") - qname("rdfs:Resource")
            
            // OWL vocabulary
            person - qname("owl:sameAs") - Iri("http://example.org/person2")
            person - qname("owl:differentFrom") - Iri("http://example.org/animal")
            
            // SHACL vocabulary
            person - qname("sh:targetClass") - qname("rdfs:Class")
            person - qname("sh:property") - qname("rdf:type")
            
            // XSD datatypes (used in smart object creation)
            person - qname("rdfs:range") - qname("xsd:string")
            person - qname("rdfs:domain") - qname("xsd:integer")
        }
        
        val triples = repo.defaultGraph.getTriples()
        
        // Verify RDF triples (insertion order is not guaranteed across providers,
        // so check both expected rdf:type values are present).
        val typeObjects = triples
            .filter { it.predicate == RDF.type && it.obj is Iri }
            .map { (it.obj as Iri).value }
            .toSet()
        assertTrue(
            "http://www.w3.org/2000/01/rdf-schema#Class" in typeObjects,
            "Should have rdf:type rdfs:Class triple"
        )
        assertTrue(
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#Statement" in typeObjects,
            "Should have rdf:type rdf:Statement triple"
        )
        
        // Verify RDFS triples
        val labelTriple = triples.find { it.predicate.value == "http://www.w3.org/2000/01/rdf-schema#label" }
        assertNotNull(labelTriple, "Should have rdfs:label triple")
        assertEquals("Person Class", (labelTriple!!.obj as Literal).lexical)
        
        // Verify OWL triples
        val sameAsTriple = triples.find { it.predicate.value == "http://www.w3.org/2002/07/owl#sameAs" }
        assertNotNull(sameAsTriple, "Should have owl:sameAs triple")
        assertEquals("http://example.org/person2", (sameAsTriple!!.obj as Iri).value)
        
        // Verify SHACL triples
        val targetClassTriple = triples.find { it.predicate.value == "http://www.w3.org/ns/shacl#targetClass" }
        assertNotNull(targetClassTriple, "Should have sh:targetClass triple")
        assertEquals("http://www.w3.org/2000/01/rdf-schema#Class", (targetClassTriple!!.obj as Iri).value)
        
        // Verify XSD datatypes in smart object creation
        val rangeTriple = triples.find { it.predicate.value == "http://www.w3.org/2000/01/rdf-schema#range" }
        assertNotNull(rangeTriple, "Should have rdfs:range triple")
        assertEquals("http://www.w3.org/2001/XMLSchema#string", (rangeTriple!!.obj as Iri).value)
        
        println("✅ Built-in prefixes test passed with ${triples.size} triples")
    }

    @Test
    fun `built-in prefixes work in graph DSL`() {
        val graph = Rdf.graph {
            // No need to declare common prefixes - they're built-in!
            val concept = Iri("http://example.org/concept")
            
            // Mix of built-in prefixes
            concept - RDF.type - qname("owl:Class")
            concept - qname("rdfs:label") - "Example Concept"
            concept - qname("owl:equivalentClass") - qname("rdfs:Resource")
            concept - qname("sh:targetClass") - qname("owl:Class")
        }
        
        val triples = graph.getTriples()
        assertEquals(4, triples.size, "Should have 4 triples")
        
        // Verify all triples use correct namespaces
        val typeTriple = triples.find { it.predicate == RDF.type }
        assertNotNull(typeTriple, "Should have rdf:type triple")
        assertEquals("http://www.w3.org/2002/07/owl#Class", (typeTriple!!.obj as Iri).value)
        
        val labelTriple = triples.find { it.predicate.value == "http://www.w3.org/2000/01/rdf-schema#label" }
        assertNotNull(labelTriple, "Should have rdfs:label triple")
        assertEquals("Example Concept", (labelTriple!!.obj as Literal).lexical)
        
        println("✅ Graph DSL built-in prefixes test passed")
    }

    @Test
    fun `built-in prefixes can be overridden`() {
        val repo = Rdf.memory()
        
        repo.add {
            // Override built-in prefix
            prefixes {
                put("rdf", "http://example.org/custom-rdf#")
            }
            
            val resource = Iri("http://example.org/resource")
            
            // Should use custom namespace, not built-in
            resource[qname("rdf:type")] = qname("rdf:CustomType")
        }
        
        val triples = repo.defaultGraph.getTriples()
        
        // Verify custom prefix was used
        val typeTriple = triples.find { it.predicate.value == "http://example.org/custom-rdf#type" }
        assertNotNull(typeTriple, "Should use custom rdf prefix")
        
        val customTypeTriple = triples.find { it.obj is Iri && (it.obj as Iri).value == "http://example.org/custom-rdf#CustomType" }
        assertNotNull(customTypeTriple, "Should use custom namespace for rdf:CustomType")
        
        println("✅ Built-in prefix override test passed")
    }

    @Test
    fun `built-in prefixes work with smart QName detection`() {
        val repo = Rdf.memory()
        
        repo.add {
            val person = Iri("http://example.org/person")
            
            // Smart QName detection with built-in prefixes
            person - RDF.type - qname("rdfs:Class")           // Both QNames → IRIs
            person - qname("rdfs:subClassOf") - qname("rdfs:Resource") // Both QNames → IRIs
            person - qname("owl:sameAs") - Iri("http://example.org/person2")  // QName + Full IRI → IRIs
            person - qname("sh:targetClass") - qname("owl:Class")      // Both QNames → IRIs
            
            // Mixed with custom prefixes
            prefixes {
                put("foaf", "http://xmlns.com/foaf/0.1/")
            }
            person - qname("foaf:name") - "Alice"               // Custom prefix + string literal
            person - qname("rdfs:label") - "Person"             // Built-in prefix + string literal
        }
        
        val triples = repo.defaultGraph.getTriples()
        
        // Verify smart detection worked with built-in prefixes
        val typeTriple = triples.find { it.predicate == RDF.type }
        assertNotNull(typeTriple, "Should have rdf:type triple")
        assertTrue(typeTriple!!.obj is Iri, "rdfs:Class should be resolved to IRI")
        assertEquals("http://www.w3.org/2000/01/rdf-schema#Class", (typeTriple.obj as Iri).value)
        
        val subClassTriple = triples.find { it.predicate.value == "http://www.w3.org/2000/01/rdf-schema#subClassOf" }
        assertNotNull(subClassTriple, "Should have rdfs:subClassOf triple")
        assertTrue(subClassTriple!!.obj is Iri, "rdfs:Resource should be resolved to IRI")
        
        val sameAsTriple = triples.find { it.predicate.value == "http://www.w3.org/2002/07/owl#sameAs" }
        assertNotNull(sameAsTriple, "Should have owl:sameAs triple")
        assertTrue(sameAsTriple!!.obj is Iri, "Full IRI should be resolved to IRI")
        
        println("✅ Built-in prefixes with smart QName detection test passed")
    }

    @Test
    fun `built-in prefixes include all expected vocabularies`() {
        val repo = Rdf.memory()
        
        repo.add {
            val resource = Iri("http://example.org/resource")
            
            // Test all built-in prefixes
            resource - RDF.type - qname("rdfs:Class")           // RDF namespace
            resource - qname("rdfs:label") - "Test Resource"      // RDFS namespace
            resource - qname("owl:sameAs") - Iri("http://example.org/other")  // OWL namespace
            resource - qname("sh:targetClass") - qname("rdfs:Class")     // SHACL namespace
            resource - qname("xsd:string") - "test"               // XSD namespace (as predicate)
            resource - RDF.type - qname("obo:BFO_0000002")        // OBO / BFO namespace
            resource - RDF.type - qname("skos:Concept")          // SKOS namespace
            resource - RDF.type - qname("prov:Activity")         // PROV namespace
            resource - RDF.type - qname("dcat:Dataset")
            resource - RDF.type - qname("void:DatasetDescription")
            resource - RDF.type - qname("geo:Feature")
            resource - RDF.type - qname("time:Instant")
            resource - qname("dcterms:title") - "T"
        }
        
        val triples = repo.defaultGraph.getTriples()
        
        // Verify all namespaces are correctly resolved
        val expectedNamespaces = listOf(
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
            "http://www.w3.org/2000/01/rdf-schema#",
            "http://www.w3.org/2002/07/owl#",
            "http://www.w3.org/ns/shacl#",
            "http://www.w3.org/2001/XMLSchema#",
            "http://www.w3.org/2004/02/skos/core#",
            "http://www.w3.org/ns/prov#",
            "http://www.w3.org/ns/dcat#",
            "http://rdfs.org/ns/void#",
            "http://www.opengis.net/ont/geosparql#",
            "http://www.w3.org/2006/time#",
        )
        
        val actualNamespaces = triples.flatMap { listOf(it.predicate.value, (it.obj as? Iri)?.value) }
            .filterNotNull()
            .filter { it.contains("://") }
            .map { it.substringBeforeLast("#") + "#" }
        
        expectedNamespaces.forEach { expectedNs ->
            assertTrue(actualNamespaces.contains(expectedNs), "Should include namespace: $expectedNs")
        }
        
        assertTrue(
            triples.any { it.predicate == RDF.type && it.obj == BFO.continuant },
            "obo:BFO_0000002 should resolve to BFO continuant IRI",
        )
        assertTrue(
            triples.any { (it.obj as? Iri)?.value?.startsWith("http://purl.obolibrary.org/obo/") == true },
            "OBO PURL base should appear on resolved BFO IRIs",
        )
        assertTrue(
            triples.any { it.predicate == RDF.type && it.obj == SKOS.Concept },
            "skos:Concept should resolve to SKOS Concept IRI",
        )
        assertTrue(
            triples.any { it.predicate == RDF.type && it.obj == PROV.Activity },
            "prov:Activity should resolve to PROV Activity IRI",
        )
        assertTrue(
            triples.any { it.predicate == RDF.type && it.obj == DCAT.Dataset },
            "dcat:Dataset should resolve to DCAT Dataset IRI",
        )
        assertTrue(
            triples.any { it.predicate == RDF.type && it.obj == VOID.DatasetDescription },
            "void:DatasetDescription should resolve to VoID DatasetDescription IRI",
        )
        assertTrue(
            triples.any { it.predicate == RDF.type && it.obj == GEO.Feature },
            "geo:Feature should resolve to GEO Feature IRI",
        )
        assertTrue(
            triples.any { it.predicate == RDF.type && it.obj == TIME.Instant },
            "time:Instant should resolve to TIME Instant IRI",
        )
        assertTrue(
            triples.any { it.predicate.value.startsWith("http://purl.org/dc/terms/") },
            "dcterms:title should resolve to Dublin Core Terms IRI",
        )
        println("✅ All built-in prefixes verified")
        println("   Built-in prefixes: rdf, rdfs, owl, sh, xsd, obo, skos, prov, dcat, dcterms, void, geo, time")
        println("   Total triples: ${triples.size}")
    }
}









