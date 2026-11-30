// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.codegen

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.annotations.ValidationMode
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassFactoryGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassWriterGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.InterfaceGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.OntologyWrapperGenerator
import com.geoknoesis.kastor.gen.processor.testing.KotlinSourceCompiler
import com.geoknoesis.kastor.gen.processor.testing.RecordingLogger
import com.geoknoesis.kastor.gen.processor.testing.XSD_NS
import com.geoknoesis.kastor.gen.processor.testing.prop
import com.geoknoesis.kastor.rdf.MutableRdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

/**
 * Compile-and-run regression tests for:
 * - >255 JVM parameter slot fallback to builder-backed immutable snapshot classes (260 properties end-to-end)
 * - `@JvmOverloads` telescopic constructors on regular data classes with defaults
 * - Java-callable unmangled `writeToGraph(MutableRdfGraph)` and `writeToGraph(MutableRdfGraph, String)` overloads
 */
class WideRecordAndJavaInteropTest {

    private fun emptyContext() = JsonLdContext(emptyMap(), typeMappings = emptyMap(), propertyMappings = emptyMap())

    @Test
    fun `260-property shape compiles and round-trips through from, toTriples, replaceInGraph, toBuilder, and equality`() {
        val properties = buildList {
            for (i in 1..80) {
                add(prop("f%03d".format(i), datatype = "${XSD_NS}string", minCount = 1, maxCount = 1))
            }
            for (i in 81..140) {
                add(prop("f%03d".format(i), datatype = "${XSD_NS}string", minCount = 0, maxCount = 1))
            }
            for (i in 141..190) {
                add(prop("f%03d".format(i), datatype = "${XSD_NS}string", minCount = 0, maxCount = null))
            }
            for (i in 191..230) {
                add(prop("f%03d".format(i), datatype = "${XSD_NS}long", minCount = 1, maxCount = 1))
            }
            for (i in 231..260) {
                add(prop("f%03d".format(i), datatype = "${XSD_NS}double", minCount = 0, maxCount = 1))
            }
        }
        val shape = ShaclShape("https://example.test/WideEntityShape", "https://example.test/WideEntity", properties)
        val model = OntologyModel(listOf(shape), emptyContext())
        val logger = RecordingLogger()
        val pkg = "gen.wide260"

        val interfaces = InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(model, pkg)
        val records = DataClassGenerator(logger, "Record", NestedMode.INTERFACE, true, ValidationAnnotations.NONE)
            .generateDataClasses(model, pkg)
        val writer = DataClassWriterGenerator(logger, "Record", NestedMode.INTERFACE)
        val factories = DataClassFactoryGenerator(logger, "Record", NestedMode.INTERFACE, writer)
            .generateFactories(model, pkg)

        val probe = """
            package $pkg

            import com.geoknoesis.kastor.gen.runtime.DefaultRdfHandle
            import com.geoknoesis.kastor.gen.runtime.RdfProjection
            import com.geoknoesis.kastor.rdf.Iri
            import com.geoknoesis.kastor.rdf.Literal
            import com.geoknoesis.kastor.rdf.RdfTriple
            import com.geoknoesis.kastor.rdf.TypedLiteral
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph
            import com.geoknoesis.kastor.rdf.vocab.XSD

            fun probe(): String {
                val g1 = MemoryGraph()
                val s1 = Iri("urn:wide:1")
                for (i in 1..80) {
                    val name = "f" + i.toString().padStart(3, '0')
                    g1.addTriple(RdfTriple(s1, Iri("https://example.test/" + name), Literal("val-" + i)))
                }
                for (i in 81..110) {
                    val name = "f" + i.toString().padStart(3, '0')
                    g1.addTriple(RdfTriple(s1, Iri("https://example.test/" + name), Literal("opt-" + i)))
                }
                for (i in 141..190) {
                    val name = "f" + i.toString().padStart(3, '0')
                    g1.addTriple(RdfTriple(s1, Iri("https://example.test/" + name), Literal("a-" + i)))
                    g1.addTriple(RdfTriple(s1, Iri("https://example.test/" + name), Literal("b-" + i)))
                }
                for (i in 191..230) {
                    val name = "f" + i.toString().padStart(3, '0')
                    g1.addTriple(RdfTriple(s1, Iri("https://example.test/" + name), TypedLiteral((10_000_000_000L + i).toString(), XSD.long)))
                }
                for (i in 231..245) {
                    val name = "f" + i.toString().padStart(3, '0')
                    g1.addTriple(RdfTriple(s1, Iri("https://example.test/" + name), TypedLiteral((i + 0.25).toString(), XSD.double)))
                }

                val rec1 = WideEntityRecordFactory.from(DefaultRdfHandle(s1, g1, emptySet()))
                check(rec1 is WideEntity) { "builder-backed record must implement WideEntity" }
                check(rec1 is RdfProjection) { "builder-backed record must implement RdfProjection" }
                check(rec1.f001 == "val-1" && rec1.f081 == "opt-81" && rec1.f140 == null)
                check(rec1.f141.toSet() == setOf("a-141", "b-141"))
                check(rec1.f191 == 10_000_000_191L && rec1.f231 == 231.25 && rec1.f260 == null)

                val s2 = Iri("urn:wide:2")
                val g2 = MemoryGraph()
                WideEntityRecordFactory.toTriples(rec1, s2).forEach { g2.addTriple(it) }
                val rec2 = WideEntityRecordFactory.from(DefaultRdfHandle(s2, g2, emptySet()))
                check(rec1 == rec2) { "round-tripped record must equal original" }
                check(rec1.hashCode() == rec2.hashCode()) { "equal records must have equal hashCode" }
                val rendered = rec1.toString()
                check(rendered.startsWith("WideEntityRecord(") && "f001=val-1" in rendered && "f260=null" in rendered)

                val modified = rec1.toBuilder().f001("updated").f260(42.5).build()
                check(modified != rec1) { "modified copy must not equal original" }
                check(modified.f001 == "updated" && modified.f002 == "val-2" && modified.f191 == 10_000_000_191L && modified.f260 == 42.5)

                WideEntityRecordFactory.replaceInGraph(g2, modified, s2)
                val rec3 = WideEntityRecordFactory.from(DefaultRdfHandle(s2, g2, emptySet()))
                check(rec3 == modified) { "replaceInGraph round-trip must match modified record" }

                val missingError = runCatching { WideEntityRecord.builder().build() }.exceptionOrNull()
                check(missingError is IllegalArgumentException && "f001" in missingError.message.orEmpty()) {
                    "missing required field must throw IllegalArgumentException naming f001, got: " + missingError
                }

                return "ok:" + rec3.f001 + ":" + rec3.f260
            }
        """.trimIndent()

        val compiled = KotlinSourceCompiler.compile(
            interfaces.values + records.values + factories.values,
            mapOf("$pkg/Probe.kt" to probe),
        )
        compiled.assertOk()

        val loader = compiled.classLoader()
        val recordClass = loader.loadClass("$pkg.WideEntityRecord")
        val builderMethod = recordClass.getMethod("builder")
        assertTrue(Modifier.isPublic(builderMethod.modifiers) && Modifier.isStatic(builderMethod.modifiers))
        assertTrue(recordClass.declaredConstructors.filterNot { it.isSynthetic }.all { Modifier.isPrivate(it.modifiers) })

        val result = loader.loadClass("$pkg.ProbeKt").getMethod("probe").invoke(null)
        assertEquals("ok:updated:42.5", result)
    }

    @Test
    fun `regular data class with default values emits JvmOverloads telescopic constructors`() {
        val shape = ShaclShape(
            "https://example.test/PersonShape",
            "https://example.test/Person",
            listOf(
                prop("name", datatype = "${XSD_NS}string", minCount = 1, maxCount = 1),
                prop("nickname", datatype = "${XSD_NS}string", minCount = 0, maxCount = 1),
                prop("tags", datatype = "${XSD_NS}string", minCount = 0, maxCount = null),
            ),
        )
        val model = OntologyModel(listOf(shape), emptyContext())
        val pkg = "gen.overloads"
        val files = DataClassGenerator(RecordingLogger(), "Record", NestedMode.INTERFACE, false, ValidationAnnotations.NONE)
            .generateDataClasses(model, pkg)

        val compiled = KotlinSourceCompiler.compile(files.values)
        compiled.assertOk()

        val clazz = compiled.classLoader().loadClass("$pkg.PersonRecord")
        val ctor1 = clazz.getConstructor(String::class.java)
        val ctor2 = clazz.getConstructor(String::class.java, String::class.java)
        val ctor3 = clazz.getConstructor(String::class.java, String::class.java, List::class.java)

        val a = ctor1.newInstance("Ada")
        val b = ctor2.newInstance("Ada", null)
        val c = ctor3.newInstance("Ada", null, emptyList<String>())
        assertEquals(a, b)
        assertEquals(b, c)
    }

    @Test
    fun `generated wrapper exposes unmangled Java-callable writeToGraph overloads`() {
        val shape = ShaclShape(
            "https://example.test/ArticleShape",
            "https://example.test/Article",
            listOf(prop("title", datatype = "${XSD_NS}string", minCount = 1, maxCount = 1)),
        )
        val model = OntologyModel(listOf(shape), emptyContext())
        val logger = RecordingLogger()
        val pkg = "gen.javainterop"

        val interfaces = InterfaceGenerator(logger, ValidationAnnotations.NONE).generateInterfaces(model, pkg)
        val wrappers = OntologyWrapperGenerator(logger, ValidationMode.NONE).generateWrappers(model, pkg)

        val probe = """
            package $pkg

            import com.geoknoesis.kastor.gen.runtime.OntoMapper
            import com.geoknoesis.kastor.gen.runtime.RdfRef
            import com.geoknoesis.kastor.rdf.Iri
            import com.geoknoesis.kastor.rdf.Literal
            import com.geoknoesis.kastor.rdf.MutableRdfGraph
            import com.geoknoesis.kastor.rdf.RdfTriple
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph

            fun probe(): String {
                val src = MemoryGraph()
                val subject = Iri("urn:article:1")
                src.addTriple(RdfTriple(subject, Iri("https://example.test/title"), Literal("Hello")))
                val article = OntoMapper.materialize(RdfRef(subject, src), Article::class.java) as ArticleWrapper

                val g1 = MemoryGraph()
                val m1 = article.javaClass.getMethod("writeToGraph", MutableRdfGraph::class.java)
                val s1 = m1.invoke(article, g1)

                val g2 = MemoryGraph()
                val m2 = article.javaClass.getMethod("writeToGraph", MutableRdfGraph::class.java, String::class.java)
                val s2 = m2.invoke(article, g2, "urn:article:copy")

                val g3 = MemoryGraph()
                val s3 = article.writeToGraph(g3, Iri("urn:article:iri"))

                val g4 = MemoryGraph()
                val s4 = article.writeToGraph(g4, null)

                check(g2.getTriples().single().subject == Iri("urn:article:copy"))
                check(g3.getTriples().single().subject == Iri("urn:article:iri"))

                return listOf(
                    s1.toString() + ":" + g1.getTriples().size,
                    s2.toString() + ":" + g2.getTriples().size,
                    s3.toString() + ":" + g3.getTriples().size,
                    s4.toString() + ":" + g4.getTriples().size,
                ).joinToString("|")
            }
        """.trimIndent()

        val compiled = KotlinSourceCompiler.compile(
            interfaces.values + wrappers.values,
            mapOf("$pkg/Probe.kt" to probe),
        )
        compiled.assertOk()

        val loader = compiled.classLoader()
        val wrapperClass = loader.loadClass("$pkg.ArticleWrapper")
        val m1 = wrapperClass.getMethod("writeToGraph", MutableRdfGraph::class.java)
        val m2 = wrapperClass.getMethod("writeToGraph", MutableRdfGraph::class.java, String::class.java)
        assertNotNull(m1)
        assertNotNull(m2)
        assertEquals(RdfResource::class.java, m1.returnType)
        assertEquals(RdfResource::class.java, m2.returnType)

        val output = loader.loadClass("$pkg.ProbeKt").getMethod("probe").invoke(null)
        assertEquals("<urn:article:1>:1|<urn:article:copy>:1|<urn:article:iri>:1|<urn:article:1>:1", output)
    }
}
