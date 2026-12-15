// SPDX-License-Identifier: Apache-2.0
/**
 * Kastor Hello World Example
 *
 * Demonstrates:
 * - Creating a managed RDF repository (`use { ... }`)
 * - Adding RDF data using the DSL
 * - Querying triples via indexed `find(...)` and SPARQL
 * - Serializing the graph to Turtle
 *
 * Run this example:
 *   ./gradlew :examples:hello-world:run
 *   or
 *   ./gradlew helloWorld
 */

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDF

fun main() {
    println("=== Kastor Hello World ===\n")

    Rdf.memory().use { repo ->
        println("Created in-memory repository")

        repo.add {
            val alice = iri("http://example.org/alice")
            alice - RDF.type - FOAF.Person
            alice has FOAF.name with "Alice"
            alice has FOAF.age with 30

            val bob = iri("http://example.org/bob")
            bob - RDF.type - FOAF.Person
            bob has FOAF.name with "Bob"
            bob has FOAF.age with 25
            bob has FOAF.knows with alice
        }
        println("Added RDF data using DSL")

        println("\nQuery Results:")
        val persons = repo.defaultGraph.find(null, RDF.type, FOAF.Person).map { it.subject }
        persons.forEach { person ->
            val name = (repo.defaultGraph.find(person, FOAF.name, null).firstOrNull()?.obj as? Literal)?.lexical ?: "Unknown"
            val age = (repo.defaultGraph.find(person, FOAF.age, null).firstOrNull()?.obj as? Literal)?.lexical?.toIntOrNull() ?: 0
            println("  - $name is $age years old")
        }

        try {
            val turtle = repo.defaultGraph.serialize(RdfFormat.TURTLE)
            println("\nSerialized Graph (Turtle):")
            println(turtle)
        } catch (e: RdfFormatException) {
            println("\nSerialization not available on this classpath (add rdf-jena or rdf-rdf4j): ${e.message}")
        }
    }

    println("\n=== Done ===")
}
