// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor

import com.geoknoesis.kastor.gen.processor.internal.core.OntoMapperProcessor
import com.geoknoesis.kastor.gen.processor.internal.core.OntoMapperProcessorProvider
import com.geoknoesis.kastor.gen.processor.testing.KotlinSourceCompiler
import com.geoknoesis.kastor.gen.processor.testing.KspRunner
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Runs the real `OntoMapperProcessor` under KSP over `@Rdf` interfaces it cannot (fully) handle: every such case is a
 * KSP diagnostic naming the type or member, instead of a `FileAlreadyExistsException`, an obscure compile error in
 * generated code, or a "No wrapper factory registered" failure at the first read.
 */
class KspOntoMapperDiagnosticsTest {

    private fun run(vararg sources: Pair<String, String>) = KspRunner.run(OntoMapperProcessorProvider(), mapOf(*sources))

    @Test
    fun `a nested and a top-level interface that map to the same wrapper name are reported`() {
        val source = """
            package com.acme.clash

            import com.geoknoesis.kastor.gen.annotations.Rdf

            class Outer {
                @Rdf(iri = "https://example.test/Inner")
                interface Inner {
                    @Rdf(iri = "https://example.test/a")
                    val a: String
                }
            }

            @Rdf(iri = "https://example.test/OuterInner")
            interface Outer_Inner {
                @Rdf(iri = "https://example.test/b")
                val b: String
            }
        """.trimIndent()
        val result = run("com/acme/clash/Clash.kt" to source)
        val error = result.errors.singleOrNull { "Outer_InnerWrapper" in it }
        assertTrue(error != null, result.errors.toString())
        assertTrue("com.acme.clash.Outer.Inner" in error && "com.acme.clash.Outer_Inner" in error, error)
        assertFalse(result.errors.any { "FileAlreadyExists" in it }, result.errors.toString())
        assertTrue(result.generated.isEmpty(), "neither wrapper is generated: " + result.generated.keys)
    }

    @Test
    fun `a class that takes the wrapper name without being a wrapper is reported as a warning`() {
        val source = """
            package com.acme.taken

            import com.geoknoesis.kastor.gen.annotations.Rdf
            import com.geoknoesis.kastor.gen.runtime.RdfBacked
            import com.geoknoesis.kastor.gen.runtime.RdfHandle

            @Rdf(iri = "https://example.test/Foo")
            interface Foo {
                @Rdf(iri = "https://example.test/a")
                val a: String
            }

            /** Unrelated to Kastor: it only happens to have the wrapper's name. */
            class FooWrapper(val foo: Foo)

            @Rdf(iri = "https://example.test/Bar")
            interface Bar {
                @Rdf(iri = "https://example.test/a")
                val a: String
            }

            /** A deliberate hand-written wrapper. */
            class BarWrapper(override val rdf: RdfHandle) : Bar, RdfBacked {
                override val a: String get() = "hand-written"
            }
        """.trimIndent()
        val result = run("com/acme/taken/Taken.kt" to source)
        assertEquals(emptyList(), result.errors)
        val warning = result.warnings.singleOrNull { "FooWrapper" in it }
        assertTrue(warning != null, result.warnings.toString())
        assertTrue("com.acme.taken.Foo" in warning && "no wrapper is generated" in warning, warning)
        assertFalse(result.warnings.any { "BarWrapper" in it }, "a real hand-written wrapper is not reported: " + result.warnings)
        assertTrue(result.generated.isEmpty(), result.generated.keys.toString())
    }

    @Test
    fun `abstract members without an Rdf annotation are errors naming the member`() {
        val source = """
            package com.acme.plain

            import com.geoknoesis.kastor.gen.annotations.Rdf

            interface Named {
                val inheritedPlain: String
            }

            @Rdf(iri = "https://example.test/Doc")
            interface Doc : Named {
                @Rdf(iri = "https://example.test/title")
                val title: String
                val forgotten: String
                fun compute(): Int
                val derived: String get() = title.uppercase()
                fun describe(): String = "doc " + title
            }
        """.trimIndent()
        val result = run("com/acme/plain/Doc.kt" to source)
        assertTrue(result.errors.any { "'forgotten'" in it && "com.acme.plain.Doc" in it && "@Rdf" in it }, result.errors.toString())
        assertTrue(result.errors.any { "'inheritedPlain'" in it && "com.acme.plain.Named" in it }, result.errors.toString())
        assertTrue(result.errors.any { "'compute'" in it }, result.errors.toString())
        assertFalse(result.errors.any { "'derived'" in it || "'describe'" in it || "'title'" in it }, result.errors.toString())
        assertTrue(result.generated.isEmpty(), "no wrapper that cannot compile is generated: " + result.generated.keys)
    }

    @Test
    fun `member types without a reader are errors naming the member and the type`() {
        val source = """
            package com.acme.types

            import com.geoknoesis.kastor.gen.annotations.Rdf

            class Plain(val x: Int)

            @Rdf(iri = "https://example.test/Doc")
            interface Doc {
                @Rdf(iri = "https://example.test/small")
                val small: Short
                @Rdf(iri = "https://example.test/at")
                val at: java.time.Instant?
                @Rdf(iri = "https://example.test/plain")
                val plain: Plain
                @Rdf(iri = "https://example.test/plains")
                val plains: List<Plain>
                @Rdf(iri = "https://example.test/title")
                val title: String
            }
        """.trimIndent()
        val result = run("com/acme/types/Doc.kt" to source)
        assertTrue(result.errors.any { "'small'" in it && "kotlin.Short" in it }, result.errors.toString())
        assertTrue(result.errors.any { "'at'" in it && "java.time.Instant" in it }, result.errors.toString())
        assertTrue(result.errors.any { "'plain'" in it && "com.acme.types.Plain" in it && "@Rdf" in it }, result.errors.toString())
        assertTrue(result.errors.any { "'plains'" in it && "com.acme.types.Plain" in it }, result.errors.toString())
        assertFalse(result.errors.any { "'title'" in it }, result.errors.toString())
    }

    @Test
    fun `type aliases are resolved to the member type they stand for`() {
        val source = """
            package com.acme.alias

            import com.geoknoesis.kastor.gen.annotations.Rdf

            typealias Name = String
            typealias Names = List<Name>
            typealias Count = Long
            typealias MaybeName = String?

            @Rdf(iri = "https://example.test/Friend")
            interface Friend {
                @Rdf(iri = "https://example.test/name")
                val name: Name
            }
            typealias Buddy = Friend

            @Rdf(iri = "https://example.test/Doc")
            interface Doc {
                @Rdf(iri = "https://example.test/name")
                var name: Name
                @Rdf(iri = "https://example.test/alias")
                val aliases: Names
                @Rdf(iri = "https://example.test/count")
                val count: Count?
                @Rdf(iri = "https://example.test/nick")
                val nick: MaybeName
                @Rdf(iri = "https://example.test/buddy")
                val buddy: Buddy?
                @Rdf(iri = "https://example.test/buddies")
                val buddies: List<Buddy>
            }
        """.trimIndent()
        val probe = """
            package com.acme.alias

            import com.geoknoesis.kastor.gen.runtime.*
            import com.geoknoesis.kastor.rdf.*
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph
            import com.geoknoesis.kastor.rdf.vocab.XSD

            fun probe(): String {
                fun p(local: String) = Iri("https://example.test/" + local)
                val g = MemoryGraph()
                val d = Iri("urn:doc")
                val ann = Iri("urn:ann")
                g.addTriple(RdfTriple(d, p("name"), Literal("N")))
                g.addTriple(RdfTriple(d, p("alias"), Literal("a")))
                g.addTriple(RdfTriple(d, p("count"), TypedLiteral("5000000000", XSD.long)))
                g.addTriple(RdfTriple(d, p("buddy"), ann))
                g.addTriple(RdfTriple(d, p("buddies"), ann))
                g.addTriple(RdfTriple(ann, p("name"), Literal("Ann")))
                val doc = OntoMapper.materialize(RdfRef(d, g), Doc::class.java)
                doc.name = "M"
                return listOf(doc.name, doc.aliases, doc.count, doc.nick, doc.buddy?.name, doc.buddies.map { it.name }).joinToString("|")
            }
        """.trimIndent()
        val result = run("com/acme/alias/Doc.kt" to source)
        assertEquals(emptyList(), result.errors)
        val compiled = KotlinSourceCompiler.compile(emptyList(), result.sources + ("com/acme/alias/Probe.kt" to probe))
        compiled.assertOk()
        val output = compiled.classLoader().loadClass("com.acme.alias.ProbeKt").getMethod("probe").invoke(null)
        assertEquals("M|[a]|5000000000|null|Ann|[Ann]", output)
    }

    @Test
    fun `an annotation of another package that is also named Rdf is not the Kastor annotation`() {
        val foreign = """
            package org.other

            annotation class Rdf(val iri: String = "")
        """.trimIndent()
        // Buddy carries only the foreign annotation: it has no wrapper, so a member of that type cannot be read.
        val source = """
            package com.acme.fqn

            import com.geoknoesis.kastor.gen.annotations.Rdf

            @org.other.Rdf(iri = "https://example.test/Buddy")
            interface Buddy {
                val name: String
            }

            @Rdf(iri = "https://example.test/Doc")
            interface Doc {
                @Rdf(iri = "https://example.test/buddy")
                val buddy: Buddy?
            }
        """.trimIndent()
        val result = run("org/other/Rdf.kt" to foreign, "com/acme/fqn/Doc.kt" to source)
        val error = result.errors.singleOrNull { "com.acme.fqn.Buddy" in it }
        assertTrue(error != null, "the member type is not an @Rdf type: " + result.errors)
        assertTrue("which generated wrappers cannot read" in error, error)
        assertFalse(result.generated.keys.any { "BuddyWrapper" in it }, result.generated.keys.toString())
    }

    @Test
    fun `a member annotated with a foreign Rdf annotation is not mapped`() {
        val foreign = """
            package org.other

            annotation class Rdf(val iri: String = "")
        """.trimIndent()
        val source = """
            package com.acme.fqn2

            import com.geoknoesis.kastor.gen.annotations.Rdf

            @Rdf(iri = "https://example.test/Doc")
            interface Doc {
                @Rdf(iri = "https://example.test/title")
                val title: String
                @org.other.Rdf(iri = "https://example.test/other")
                val other: String
            }
        """.trimIndent()
        val result = run("org/other/Rdf.kt" to foreign, "com/acme/fqn2/Doc.kt" to source)
        // `other` is abstract and has no Kastor @Rdf: the wrapper cannot implement it, which is reported as such.
        assertTrue(result.errors.any { "'other'" in it && "com.acme.fqn2.Doc" in it && "@Rdf" in it }, result.errors.toString())
        assertFalse(result.generated.values.any { "https://example.test/other" in it }, "the foreign annotation's IRI is not used")
    }

    @Test
    fun `a member of a generic type is reported instead of generating a wrapper for the raw type`() {
        val source = """
            package com.acme.generic

            import com.geoknoesis.kastor.gen.annotations.Rdf

            @Rdf(iri = "https://example.test/Box")
            interface Box<T> {
                @Rdf(iri = "https://example.test/label")
                val label: String
            }

            @Rdf(iri = "https://example.test/Holder")
            interface Holder {
                @Rdf(iri = "https://example.test/box")
                val box: Box<String>
                @Rdf(iri = "https://example.test/boxes")
                val boxes: List<Box<String>>
            }
        """.trimIndent()
        val result = run("com/acme/generic/Generic.kt" to source)
        assertTrue(result.errors.any { "'box'" in it && "generic types are not supported" in it }, result.errors.toString())
        assertTrue(result.errors.any { "'boxes'" in it && "generic types are not supported" in it }, result.errors.toString())
        // Box itself: a wrapper `BoxWrapper : Box` would not compile (missing type argument).
        assertTrue(
            result.errors.any { "com.acme.generic.Box" in it && "type parameters <T>" in it },
            result.errors.toString(),
        )
        assertFalse(result.generated.keys.any { it.endsWith("BoxWrapper.kt") }, result.generated.keys.toString())
    }

    @Test
    fun `a member inherited from a generic supertype is read with the substituted type argument`() {
        val source = """
            package com.acme.inherit

            import com.geoknoesis.kastor.gen.annotations.Rdf

            interface Named<T> {
                @Rdf(iri = "https://example.test/value")
                val value: T
                @Rdf(iri = "https://example.test/values")
                val values: List<T>
            }

            @Rdf(iri = "https://example.test/Tag")
            interface Tag : Named<Int>
        """.trimIndent()
        val probe = """
            package com.acme.inherit

            import com.geoknoesis.kastor.gen.runtime.*
            import com.geoknoesis.kastor.rdf.*
            import com.geoknoesis.kastor.rdf.provider.MemoryGraph
            import com.geoknoesis.kastor.rdf.vocab.XSD

            fun probe(): String {
                val g = MemoryGraph()
                val t = Iri("urn:tag")
                g.addTriple(RdfTriple(t, Iri("https://example.test/value"), TypedLiteral("7", XSD.int)))
                g.addTriple(RdfTriple(t, Iri("https://example.test/values"), TypedLiteral("8", XSD.int)))
                val tag = OntoMapper.materialize(RdfRef(t, g), Tag::class.java)
                return "" + (tag.value + 1) + "|" + tag.values
            }
        """.trimIndent()
        val result = run("com/acme/inherit/Tag.kt" to source)
        assertEquals(emptyList(), result.errors)
        val compiled = KotlinSourceCompiler.compile(emptyList(), result.sources + ("com/acme/inherit/Probe.kt" to probe))
        compiled.assertOk()
        assertEquals("8|[8]", compiled.classLoader().loadClass("com.acme.inherit.ProbeKt").getMethod("probe").invoke(null))
    }

    private fun assertRejected(decl: String, qualified: String, vararg fragments: String) {
        val fine = """
            @Rdf(iri = "https://example.test/Fine")
            interface Fine {
                @Rdf(iri = "https://example.test/n")
                val n: String
            }
        """.trimIndent()
        val source = "package com.acme.kinds\n\nimport com.geoknoesis.kastor.gen.annotations.Rdf\n\n" + decl.trimIndent() + "\n\n" + fine + "\n"
        val result = run("com/acme/kinds/Kinds.kt" to source)
        val error = result.errors.singleOrNull { qualified in it && "no wrapper is generated" in it }
        assertTrue(error != null, result.errors.toString())
        fragments.forEach { assertTrue(it in error, "'$it' missing from: $error") }
        assertEquals(listOf("FineWrapper.kt"), result.generated.keys.map { it.substringAfterLast('/') }, result.generated.keys.toString())
        assertEquals(1, result.errors.size, result.errors.toString())
    }

    @Test
    fun `an @Rdf class is reported instead of generating a wrapper that cannot compile`() =
        assertRejected(
            """
            @Rdf(iri = "https://example.test/C")
            class C {
                @Rdf(iri = "https://example.test/a")
                val a: String = ""
            }
            """,
            "com.acme.kinds.C", "a class", "interfaces only",
        )

    @Test
    fun `an @Rdf abstract class is reported`() =
        assertRejected(
            """
            @Rdf(iri = "https://example.test/A")
            abstract class A {
                @Rdf(iri = "https://example.test/a")
                abstract val a: String
            }
            """,
            "com.acme.kinds.A", "an abstract class",
        )

    @Test
    fun `an @Rdf object is reported`() =
        assertRejected(
            """
            @Rdf(iri = "https://example.test/O")
            object O
            """,
            "com.acme.kinds.O", "an object",
        )

    @Test
    fun `a file-private @Rdf interface is reported`() =
        assertRejected(
            """
            @Rdf(iri = "https://example.test/P")
            private interface P {
                @Rdf(iri = "https://example.test/a")
                val a: String
            }
            """,
            "com.acme.kinds.P", "it is private",
        )

    @Test
    fun `a private nested @Rdf interface and an interface nested in a private class are reported`() {
        assertRejected(
            """
            class Outer {
                @Rdf(iri = "https://example.test/N")
                private interface N {
                    @Rdf(iri = "https://example.test/a")
                    val a: String
                }
            }
            """,
            "com.acme.kinds.Outer.N", "it is private",
        )
        assertRejected(
            """
            private class Hidden {
                @Rdf(iri = "https://example.test/N")
                interface N {
                    @Rdf(iri = "https://example.test/a")
                    val a: String
                }
            }
            """,
            "com.acme.kinds.Hidden.N", "enclosing com.acme.kinds.Hidden is private",
        )
    }

    @Test
    fun `a generic @Rdf interface is reported`() =
        assertRejected(
            """
            @Rdf(iri = "https://example.test/G")
            interface G<A, B> {
                @Rdf(iri = "https://example.test/a")
                val a: String
            }
            """,
            "com.acme.kinds.G", "type parameters <A, B>",
        )

    @Test
    fun `var on list, enum and RDF term members is a KSP error and generates no wrapper`() {
        val source = """
            package com.acme.mut

            import com.geoknoesis.kastor.gen.annotations.Rdf
            import com.geoknoesis.kastor.rdf.Iri
            import com.geoknoesis.kastor.rdf.RdfResource

            enum class Status { OPEN, CLOSED }

            @Rdf(iri = "https://example.test/Doc")
            interface Doc {
                @Rdf(iri = "https://example.test/tags")
                var tags: List<String>
                @Rdf(iri = "https://example.test/status")
                var status: Status
                @Rdf(iri = "https://example.test/homepage")
                var homepage: Iri?
                @Rdf(iri = "https://example.test/ref")
                var ref: RdfResource?
            }
        """.trimIndent()
        val result = run("com/acme/mut/Doc.kt" to source)
        for (member in listOf("'tags'", "'status'", "'homepage'", "'ref'")) {
            assertTrue(result.errors.any { member in it && "not supported for generated mutation" in it }, result.errors.toString())
        }
        assertTrue(result.generated.isEmpty(), "no uncompilable wrapper should be generated: " + result.generated.keys)
    }

    @Test
    fun `an unresolved QName on an @Rdf interface class is a KSP error and generates no wrapper`() {
        val source = """
            package com.acme.badqname

            import com.geoknoesis.kastor.gen.annotations.Rdf

            @Rdf(iri = "missing:Thing")
            interface Thing {
                @Rdf(iri = "https://example.test/name")
                val name: String
            }
        """.trimIndent()
        val result = run("com/acme/badqname/Thing.kt" to source)
        assertTrue(result.errors.any { "missing:Thing" in it }, result.errors.toString())
        assertTrue(result.generated.isEmpty(), "no wrapper should be generated when class QName fails: " + result.generated.keys)
    }

    @Test
    fun `generated wrappers declare isolating dependencies and include referenced enum and typealias files`() {
        val captured = mutableListOf<Triple<String, Boolean, Set<String>>>()
        val provider = SymbolProcessorProvider { env ->
            val delegate = env.codeGenerator
            val recording = Proxy.newProxyInstance(
                CodeGenerator::class.java.classLoader,
                arrayOf(CodeGenerator::class.java),
            ) { _, method, args ->
                if (method.name == "createNewFile" && args != null && args.size >= 3) {
                    val deps = args[0] as Dependencies
                    captured += Triple(
                        args[2] as String,
                        deps.aggregating,
                        deps.originatingFiles.map { it.fileName }.toSet(),
                    )
                }
                method.invoke(delegate, *(args ?: emptyArray()))
            } as CodeGenerator
            OntoMapperProcessor(recording, env.logger, env.options)
        }
        val result = KspRunner.run(
            provider,
            mapOf(
                "com/acme/deps/Base.kt" to """
                    package com.acme.deps
                    import com.geoknoesis.kastor.gen.annotations.Rdf
                    interface Base {
                        @Rdf(iri = "https://example.test/id")
                        val id: String
                    }
                """.trimIndent(),
                "com/acme/deps/Status.kt" to """
                    package com.acme.deps
                    enum class Status { OPEN, CLOSED }
                """.trimIndent(),
                "com/acme/deps/Aliases.kt" to """
                    package com.acme.deps
                    typealias StatusList = List<Status>
                """.trimIndent(),
                "com/acme/deps/Unrelated.kt" to """
                    package com.acme.deps
                    class Unrelated
                """.trimIndent(),
                "com/acme/deps/Doc.kt" to """
                    package com.acme.deps
                    import com.geoknoesis.kastor.gen.annotations.Rdf
                    @Rdf(iri = "https://example.test/Doc")
                    interface Doc : Base {
                        @Rdf(iri = "https://example.test/statuses")
                        val statuses: StatusList
                    }
                """.trimIndent(),
            ),
        )
        assertEquals(emptyList(), result.errors)
        val (_, aggregating, fileNames) = captured.single { it.first == "DocWrapper" }
        assertFalse(aggregating, "wrapper files must be isolating so unrelated file edits do not re-trigger generation")
        assertEquals(setOf("Doc.kt", "Base.kt", "Aliases.kt", "Status.kt"), fileNames)
    }
}
