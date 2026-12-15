// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.Var
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Verifies clean unmangled Java-21-compatible JVM signatures on SPARQL AST nodes and builders
 * now that [Iri] and query marker types are regular final classes (no value-class name mangling).
 */
class SparqlAstBinaryCompatibilityTest {

    private val iri = Iri::class.java
    private val list = List::class.java
    private val bool = Boolean::class.javaPrimitiveType!!
    private val int = Int::class.javaPrimitiveType!!
    private val marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker")
    private val any = Any::class.java

    @Test
    fun `COPY MOVE and ADD expose clean unmangled Java accessors and copy`() {
        val cases = listOf(
            CopyOperationAst(Iri("urn:s"), Iri("urn:d")) to CopyOperationAst(Iri("urn:s"), Iri("urn:y"), silent = true),
            MoveOperationAst(Iri("urn:s"), Iri("urn:d")) to MoveOperationAst(Iri("urn:s"), Iri("urn:y"), silent = true),
            AddOperationAst(Iri("urn:s"), Iri("urn:d")) to AddOperationAst(Iri("urn:s"), Iri("urn:y"), silent = true),
        )
        for ((operation, expected) in cases) {
            val type = operation.javaClass
            assertTrue(type.methods.none { '-' in it.name }, "unexpected mangled method in ${type.simpleName}")
            assertEquals(Iri("urn:s"), type.getMethod("getSource").invoke(operation))
            assertEquals(Iri("urn:d"), type.getMethod("getDestination").invoke(operation))
            assertEquals(
                expected,
                type.getMethod("copy", iri, iri, bool, list, list, iri)
                    .invoke(operation, Iri("urn:s"), Iri("urn:y"), true, emptyList<Iri>(), emptyList<Iri>(), null),
            )
            assertNotNull(type.getConstructor(iri, iri, bool, list, list, iri))
        }
    }

    @Test
    fun `CLEAR and DROP expose clean unmangled Java constructors and copy`() {
        val scope = GraphScope::class.java
        val clear = ClearOperationAst::class.java
        assertTrue(clear.methods.none { '-' in it.name })
        assertEquals(
            ClearOperationAst(Iri("urn:g"), silent = true),
            clear.getConstructor(iri, bool, list, list, iri, scope)
                .newInstance(Iri("urn:g"), true, emptyList<Iri>(), emptyList<Iri>(), null, GraphScope.DEFAULT),
        )
        assertEquals(
            ClearOperationAst(Iri("urn:h"), silent = true),
            clear.getMethod("copy", iri, bool, list, list, iri, scope)
                .invoke(ClearOperationAst(Iri("urn:g")), Iri("urn:h"), true, emptyList<Iri>(), emptyList<Iri>(), null, GraphScope.DEFAULT),
        )

        val drop = DropOperationAst::class.java
        assertTrue(drop.methods.none { '-' in it.name })
        assertEquals(
            DropOperationAst(null, silent = true),
            drop.getConstructor(iri, bool, list, list, iri, scope)
                .newInstance(null, true, emptyList<Iri>(), emptyList<Iri>(), null, GraphScope.DEFAULT),
        )
    }

    @Test
    fun `INSERT DATA DELETE DATA and DELETE-INSERT expose clean unmangled signatures`() {
        val triple = TriplePatternAst(Var("s"), Iri("urn:p"), Literal("o"))
        for (type in listOf(InsertDataOperationAst::class.java, DeleteDataOperationAst::class.java)) {
            assertTrue(type.methods.none { '-' in it.name })
            val built = type.getConstructor(list, list, list, iri, list)
                .newInstance(listOf(triple), emptyList<Iri>(), emptyList<Iri>(), null, emptyList<QuadBlockAst>())
            assertEquals(listOf(triple), type.getMethod("getData").invoke(built))
            assertEquals(
                built,
                type.getMethod("copy", list, list, list, iri, list)
                    .invoke(built, listOf(triple), emptyList<Iri>(), emptyList<Iri>(), null, emptyList<QuadBlockAst>()),
            )
        }
        val modify = ModifyOperationAst::class.java
        assertTrue(modify.methods.none { '-' in it.name })
        val graphPattern = GraphPatternAst::class.java
        assertEquals(
            ModifyOperationAst(delete = listOf(triple)),
            modify.getConstructor(list, list, graphPattern, list, list, iri, list, list)
                .newInstance(listOf(triple), emptyList<TriplePatternAst>(), null, emptyList<Iri>(), emptyList<Iri>(), null, emptyList<QuadBlockAst>(), emptyList<QuadBlockAst>()),
        )
    }

    @Test
    fun `aggregates keep clean constructor and copy`() {
        val type = AggregateExpressionAst::class.java
        val function = AggregateFunction::class.java
        val expression = ExpressionAst::class.java
        val x = TermExpressionAst(Var("x"))
        assertEquals(
            AggregateExpressionAst(AggregateFunction.SUM, x, true),
            type.getConstructor(function, expression, bool).newInstance(AggregateFunction.SUM, x, true),
        )
        assertEquals(
            AggregateExpressionAst(AggregateFunction.SUM, x),
            type.getConstructor(function, expression, bool, int, marker).newInstance(AggregateFunction.SUM, x, true, 0b100, null),
        )
        val count = AggregateExpressionAst(AggregateFunction.COUNT, x)
        assertEquals(
            AggregateExpressionAst(AggregateFunction.MAX, x, true),
            type.getMethod("copy", function, expression, bool).invoke(count, AggregateFunction.MAX, x, true),
        )
        assertEquals(
            AggregateExpressionAst(AggregateFunction.MAX, x),
            type.getMethod("copy\$default", type, function, expression, bool, int, any).invoke(null, count, AggregateFunction.MAX, null, false, 0b110, null),
        )
    }

    @Test
    fun `builders expose clean unmangled Java methods`() {
        val builder = UpdateBuilder::class.java
        assertTrue(builder.methods.none { '-' in it.name }, "unexpected mangled method on UpdateBuilder")
        val update = UpdateBuilder()
        builder.getMethod("copy", iri, iri, bool).invoke(update, Iri("urn:a"), Iri("urn:b"), false)
        builder.getMethod("move", iri, iri, bool).invoke(update, Iri("urn:a"), Iri("urn:b"), true)
        builder.getMethod("add", iri, iri, bool).invoke(update, Iri("urn:a"), Iri("urn:b"), false)
        assertEquals(
            listOf(
                CopyOperationAst(Iri("urn:a"), Iri("urn:b")),
                MoveOperationAst(Iri("urn:a"), Iri("urn:b"), silent = true),
                AddOperationAst(Iri("urn:a"), Iri("urn:b")),
            ),
            update.build().operations,
        )
        assertNotNull(PatternBuilder::class.java.getMethod("filter", Function0::class.java))
    }
}
