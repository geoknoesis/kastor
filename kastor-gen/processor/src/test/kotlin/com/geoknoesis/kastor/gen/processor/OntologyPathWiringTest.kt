// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor

import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyClass
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.core.OntoMapperProcessor
import com.geoknoesis.kastor.gen.processor.internal.core.OntologyProcessor
import com.geoknoesis.kastor.gen.processor.internal.core.OntologyProcessorProvider
import com.geoknoesis.kastor.gen.processor.internal.core.mergeOntologyClasses
import com.geoknoesis.kastor.gen.processor.testing.KotlinSourceCompiler
import com.geoknoesis.kastor.gen.processor.testing.KspRunner
import com.geoknoesis.kastor.gen.processor.testing.RecordingLogger
import com.geoknoesis.kastor.gen.processor.testing.prop
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSName
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeReference
import com.google.devtools.ksp.symbol.KSValueArgument
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.lang.reflect.Proxy
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Regression tests for:
 * - Wiring `ontologyPath` OWL/RDFS superclass relationships & metadata into `OntologyModel`
 *   for both Instance DSL and interface/wrapper generation
 * - `mergeOntologyClasses` transitive unshaped-ancestor resolution and cycle safety
 * - `OntoMapperProcessor` deferring only owned invalid `KSClassDeclaration` symbols
 */
class OntologyPathWiringTest {

    @TempDir
    lateinit var resources: File

    private val hierarchyOntology = """
        @prefix owl: <http://www.w3.org/2002/07/owl#> .
        @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
        @prefix ex: <https://example.test/> .

        ex:Agent a owl:Class .
        ex:Person a owl:Class ; rdfs:subClassOf ex:Agent .
        ex:Staff a owl:Class ; rdfs:subClassOf ex:Person .
        ex:Manager a owl:Class ; rdfs:subClassOf ex:Staff .
    """.trimIndent()

    private val shapesWithoutHierarchy = """
        @prefix sh: <http://www.w3.org/ns/shacl#> .
        @prefix ex: <https://example.test/> .
        @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .

        ex:AgentShape a sh:NodeShape ; sh:targetClass ex:Agent ;
            sh:property [ sh:path ex:name ; sh:name "name" ; sh:datatype xsd:string ; sh:minCount 1 ; sh:maxCount 1 ] .

        ex:PersonShape a sh:NodeShape ; sh:targetClass ex:Person ;
            sh:property [ sh:path ex:email ; sh:name "email" ; sh:datatype xsd:string ; sh:maxCount 1 ] .

        ex:ManagerShape a sh:NodeShape ; sh:targetClass ex:Manager ;
            sh:property [ sh:path ex:department ; sh:name "department" ; sh:datatype xsd:string ; sh:maxCount 1 ] .
    """.trimIndent()

    @Test
    fun `ontologyPath wires OWL superclass hierarchy into generated Instance DSL and interfaces`() {
        File(resources, "hierarchy.owl.ttl").writeText(hierarchyOntology)
        File(resources, "org.shacl.ttl").writeText(shapesWithoutHierarchy)
        val options = mapOf(
            OntologyProcessor.RESOURCES_OPTION to resources.absolutePath,
            OntologyProcessor.RESOURCES_TRACKED_OPTION to "true",
        )

        val dslMarker = """
            @file:Rdf(
                shacl = "org.shacl.ttl",
                ontologyPath = "hierarchy.owl.ttl",
                generateDsl = true,
                dslName = "org",
                packageName = "gen.orgdsl",
            )
            package gen.orgdsl
            import com.geoknoesis.kastor.gen.annotations.Rdf
        """.trimIndent()

        val ifaceMarker = """
            @file:Rdf(
                shacl = "org.shacl.ttl",
                ontologyPath = "hierarchy.owl.ttl",
                validationAnnotations = ValidationAnnotations.NONE,
                packageName = "gen.orgmodel",
            )
            package gen.orgmodel
            import com.geoknoesis.kastor.gen.annotations.Rdf
            import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
        """.trimIndent()

        val result = KspRunner.run(
            OntologyProcessorProvider(),
            mapOf(
                "gen/orgdsl/Marker.kt" to dslMarker,
                "gen/orgmodel/Marker.kt" to ifaceMarker,
            ),
            options,
        )
        assertEquals(emptyList(), result.errors, result.errors.toString())

        val probe = """
            package gen.probe

            import com.geoknoesis.kastor.gen.runtime.OntoMapper
            import com.geoknoesis.kastor.gen.runtime.RdfRef
            import com.geoknoesis.kastor.rdf.Iri
            import gen.orgdsl.org
            import gen.orgmodel.Agent
            import gen.orgmodel.Manager
            import gen.orgmodel.Person

            fun probe(): String {
                val graph = org {
                    manager("urn:mgr:1") {
                        name("Ada")
                        email("ada@example.test")
                        department("Engineering")
                    }
                }.build()

                val mgr: Manager = OntoMapper.materialize(RdfRef(Iri("urn:mgr:1"), graph), Manager::class.java)
                val asPerson: Person = mgr
                val asAgent: Agent = asPerson
                return listOf(asAgent.name, asPerson.email, mgr.department).joinToString("|")
            }
        """.trimIndent()

        val compiled = KotlinSourceCompiler.compile(emptyList(), result.sources + ("gen/probe/Probe.kt" to probe))
        compiled.assertOk()
        val output = compiled.classLoader().loadClass("gen.probe.ProbeKt").getMethod("probe").invoke(null)
        assertEquals("Ada|ada@example.test|Engineering", output)
    }

    @Test
    fun `mergeOntologyClasses resolves transitive unshaped ancestors, preserves metadata, and tolerates cycles`() {
        val base = OntologyModel(
            shapes = listOf(
                ShaclShape("urn:s:A", "https://example.test/A", listOf(prop("a"))),
                ShaclShape("urn:s:C", "https://example.test/C", listOf(prop("c"))),
            ),
            context = JsonLdContext(prefixes = emptyMap(), typeMappings = emptyMap(), propertyMappings = emptyMap()),
        )
        val classes = listOf(
            OntologyClass("https://example.test/A", "A", listOf("https://example.test/B")),
            OntologyClass("https://example.test/B", "B", listOf("https://example.test/A")),
            OntologyClass("https://example.test/C", "C", listOf("https://example.test/B")),
        )

        val merged = mergeOntologyClasses(base, classes)
        assertEquals(3, merged.ontologyClasses.size)
        val shapeC = merged.shapes.single { it.targetClass == "https://example.test/C" }
        assertTrue("https://example.test/A" in shapeC.parentClasses, shapeC.parentClasses.toString())
        assertTrue("https://example.test/B" in shapeC.parentClasses, shapeC.parentClasses.toString())
        val shapeA = merged.shapes.single { it.targetClass == "https://example.test/A" }
        assertTrue("https://example.test/A" !in shapeA.parentClasses, "self must never be added as parent")
    }

    @Test
    fun `OntoMapperProcessor defers only owned invalid KSClassDeclarations`() {
        val ksFile = fakeSymbol<KSFile>(rdfAnnotation(shacl = "a.ttl"), valid = false)
        val ksProp = fakeSymbol<KSPropertyDeclaration>(rdfAnnotation(iri = "https://example.test/p"), valid = false)
        val shaclClass = fakeSymbol<KSClassDeclaration>(rdfAnnotation(shacl = "a.ttl"), valid = false)
        val ownedInvalid = fakeSymbol<KSClassDeclaration>(rdfAnnotation(iri = "https://example.test/Pending"), valid = false)
        val foreignInvalid = fakeSymbol<KSClassDeclaration>(
            rdfAnnotation(iri = "https://example.test/Other", fqn = "org.other.Rdf"),
            valid = false,
        )

        val resolver: Resolver = proxy { m, _ ->
            when (m) {
                "getSymbolsWithAnnotation" -> sequenceOf<KSAnnotated>(
                    ksFile,
                    ksProp,
                    shaclClass,
                    ownedInvalid,
                    foreignInvalid,
                )
                else -> throw UnsupportedOperationException(m)
            }
        }
        val codeGenerator: CodeGenerator = proxy { m, _ -> throw UnsupportedOperationException(m) }
        val processor = OntoMapperProcessor(codeGenerator, RecordingLogger(), emptyMap())

        val deferred = processor.process(resolver)
        assertEquals(listOf<KSAnnotated>(ownedInvalid), deferred)
    }

    private inline fun <reified T> proxy(crossinline handler: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args?.get(0)
                "toString" -> "${T::class.simpleName}-proxy"
                else -> handler(method.name, args ?: emptyArray())
            }
        } as T

    private fun ksName(value: String): KSName = proxy { m, _ ->
        when (m) {
            "asString", "getShortName" -> value
            "getQualifier" -> ""
            else -> throw UnsupportedOperationException(m)
        }
    }

    private fun rdfAnnotation(
        iri: String = "",
        shacl: String = "",
        fqn: String = "com.geoknoesis.kastor.gen.annotations.Rdf",
    ): KSAnnotation {
        val decl: KSDeclaration = proxy { m, _ ->
            when (m) {
                "getQualifiedName" -> ksName(fqn)
                else -> throw UnsupportedOperationException(m)
            }
        }
        val type: KSType = proxy { m, _ ->
            when (m) {
                "getDeclaration" -> decl
                else -> throw UnsupportedOperationException(m)
            }
        }
        val typeRef: KSTypeReference = proxy { m, _ ->
            when (m) {
                "resolve" -> type
                else -> throw UnsupportedOperationException(m)
            }
        }
        val args = listOf("iri" to iri, "shacl" to shacl).map { (k, v) ->
            proxy<KSValueArgument> { m, _ ->
                when (m) {
                    "getName" -> ksName(k)
                    "getValue" -> v
                    else -> throw UnsupportedOperationException(m)
                }
            }
        }
        return proxy { m, _ ->
            when (m) {
                "getShortName" -> ksName("Rdf")
                "getAnnotationType" -> typeRef
                "getArguments" -> args
                else -> throw UnsupportedOperationException(m)
            }
        }
    }

    private inline fun <reified T : KSAnnotated> fakeSymbol(annotation: KSAnnotation, valid: Boolean): T =
        proxy { m, _ ->
            when (m) {
                "getAnnotations" -> sequenceOf(annotation)
                "accept" -> valid
                else -> throw UnsupportedOperationException(m)
            }
        }
}
