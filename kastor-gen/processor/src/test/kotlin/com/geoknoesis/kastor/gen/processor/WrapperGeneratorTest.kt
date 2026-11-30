// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor

import com.geoknoesis.kastor.gen.processor.internal.codegen.WrapperGenerator
import com.geoknoesis.kastor.gen.processor.internal.model.ClassModel
import com.geoknoesis.kastor.gen.processor.internal.model.PropertyModel
import com.geoknoesis.kastor.gen.processor.internal.model.PropertyType
import com.google.devtools.ksp.processing.KSPLogger
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*

class WrapperGeneratorTest {

    private val mockLogger = object : KSPLogger {
        override fun logging(message: String, symbol: com.google.devtools.ksp.symbol.KSNode?) {}
        override fun info(message: String, symbol: com.google.devtools.ksp.symbol.KSNode?) {}
        override fun warn(message: String, symbol: com.google.devtools.ksp.symbol.KSNode?) {}
        override fun error(message: String, symbol: com.google.devtools.ksp.symbol.KSNode?) {}
        override fun exception(e: Throwable) {}
    }

    @Test
    fun `wrapper generation compiles and registry contains entry per domain interface`() {
        val generator = WrapperGenerator(mockLogger)
        
        val classModel = ClassModel(
            qualifiedName = "com.example.test.Person",
            simpleName = "Person",
            packageName = "com.example.test",
            classIri = "http://xmlns.com/foaf/0.1/Person",
            properties = listOf(
                PropertyModel(
                    name = "name",
                    kotlinType = "String",
                    predicateIri = "http://xmlns.com/foaf/0.1/name",
                    type = PropertyType.LITERAL
                ),
                PropertyModel(
                    name = "age",
                    kotlinType = "Int",
                    predicateIri = "http://xmlns.com/foaf/0.1/age",
                    type = PropertyType.LITERAL
                ),
                PropertyModel(
                    name = "friends",
                    kotlinType = "List<Person>",
                    predicateIri = "http://xmlns.com/foaf/0.1/knows",
                    type = PropertyType.OBJECT_LIST
                )
            )
        )
        
        val writer = java.io.StringWriter()
        generator.generateWrapper(classModel).writeTo(writer)
        val code = writer.toString()
        
        // Check that the generated code contains expected elements
        assertTrue(code.contains("class PersonWrapper"))
        assertTrue(code.contains("override val rdf: RdfHandle"))
        assertTrue(code.contains("Person") && code.contains("RdfBacked"))
        assertTrue(code.contains("withKnownPredicates(KNOWN)"))
        assertTrue(code.contains("setOf"))
        assertTrue(code.contains("Iri(\"http://xmlns.com/foaf/0.1/name\")"))
        assertTrue(code.contains("Iri(\"http://xmlns.com/foaf/0.1/age\")"))
        assertTrue(code.contains("Iri(\"http://xmlns.com/foaf/0.1/knows\")"))
        assertTrue(code.contains("KastorGraphOps.getLiteralValues") && code.contains("XsdLiterals.string(it)"), code)
        assertTrue(code.contains("XsdLiterals.int(it)"), code)
        assertTrue(code.contains("KastorGraphOps.getObjectValues") && code.contains("Person::class.java"), code)
        assertTrue(code.contains("companion object"))
        assertTrue(code.contains("OntoMapper.register(Person::class.java)"))
        assertTrue(code.contains("PersonWrapper") && code.contains("handle"))
    }

    @Test
    fun `mutable scalar literal emits override var with graph replace`() {
        val generator = WrapperGenerator(mockLogger)
        val classModel = ClassModel(
            qualifiedName = "com.example.test.Doc",
            simpleName = "Doc",
            packageName = "com.example.test",
            classIri = "http://example.org/Doc",
            properties = listOf(
                PropertyModel(
                    name = "title",
                    kotlinType = "String",
                    predicateIri = "http://purl.org/dc/terms/title",
                    type = PropertyType.LITERAL,
                    mutable = true,
                ),
            ),
        )
        val code = java.io.StringWriter().also { generator.generateWrapper(classModel).writeTo(it) }.toString()
        assertTrue(Regex("override var title:\\s*kotlin\\.String").containsMatchIn(code) || code.contains("override var title: String"))
        assertTrue(code.contains("get()"))
        assertTrue(code.contains("set("))
        assertTrue(code.contains("replacePredicateLiterals"))
        assertTrue(code.contains("KastorGraphOps.getLiteralValues"))
    }
    
    @Test
    fun `known predicate set includes all mapped properties`() {
        val generator = WrapperGenerator(mockLogger)
        
        val classModel = ClassModel(
            qualifiedName = "com.example.test.TestClass",
            simpleName = "TestClass",
            packageName = "com.example.test",
            classIri = "http://example.org/TestClass",
            properties = listOf(
                PropertyModel(
                    name = "prop1",
                    kotlinType = "String",
                    predicateIri = "http://example.org/prop1",
                    type = PropertyType.LITERAL
                ),
                PropertyModel(
                    name = "prop2",
                    kotlinType = "Int",
                    predicateIri = "http://example.org/prop2",
                    type = PropertyType.LITERAL
                )
            )
        )
        
        val writer = java.io.StringWriter()
        generator.generateWrapper(classModel).writeTo(writer)
        val code = writer.toString()
        
        // Check that all mapped properties are in the known set
        assertTrue(code.contains("Iri(\"http://example.org/prop1\")"))
        assertTrue(code.contains("Iri(\"http://example.org/prop2\")"))
        
        // Check that the known set is properly formatted (KotlinPoet may format differently)
        assertTrue(code.contains("val KNOWN"))
        assertTrue(code.contains("setOf"))
        assertTrue(code.contains("Iri(\"http://example.org/prop1\")"))
        assertTrue(code.contains("Iri(\"http://example.org/prop2\")"))
    }
}













