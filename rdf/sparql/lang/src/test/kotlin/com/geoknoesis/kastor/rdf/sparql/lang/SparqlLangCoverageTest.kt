// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.sparql.lang

import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.SparqlExtensionFunction
import com.geoknoesis.kastor.rdf.Var
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SparqlLangCoverageTest {

    @Test
    fun `SelectBuilder addCommonPrefixes supports every documented prefix and rejects unknown ones`() {
        val allPrefixes = arrayOf(
            "foaf", "rdf", "rdfs", "owl", "xsd", "dc", "dcterms", "schema",
            "dbpedia", "wikidata", "skos", "prov", "dcat", "void", "geo", "time",
        )
        val query = select("s") {
            addCommonPrefixes(*allPrefixes)
            where { triple(Var("s"), Var("p"), Var("o")) }
        }
        for (p in allPrefixes) {
            assertTrue(query.sparql.contains("PREFIX $p:"), "missing prefix $p in ${query.sparql}")
        }
        assertThrows(IllegalArgumentException::class.java) {
            select("s") { addCommonPrefixes("no_such_vocab") }
        }
    }

    @Test
    fun `SparqlQueryIntegration converts all AST query and update forms`() {
        val s = Var("s")
        val p = Var("p")
        val o = Var("o")
        val selectAst = SelectBuilder(listOf(VariableSelectItemAst(s))).apply { where { triple(s, p, o) } }.build()
        val askAst = AskBuilder().apply { where { triple(s, p, o) } }.build()
        val constructAst = ConstructBuilder().apply {
            template { triple(s, p, o) }
            where { triple(s, p, o) }
        }.build()
        val describeAst = DescribeBuilder(listOf(Iri("http://example.org/a"))).build()
        val updateAst = UpdateBuilder().apply {
            clear()
            load(Iri("http://example.org/data.ttl"), into = Iri("http://example.org/g"), silent = true)
        }.build()

        assertTrue(selectAst.toSparqlSelect().sparql.contains("SELECT"))
        assertTrue(askAst.toSparqlAsk().sparql.contains("ASK"))
        assertTrue(constructAst.toSparqlConstruct().sparql.contains("CONSTRUCT"))
        assertTrue(describeAst.toSparqlDescribe().sparql.contains("DESCRIBE"))
        assertTrue(updateAst.toUpdateQuery().sparql.contains("CLEAR"))
        assertTrue(updateAst.toUpdateQuery().sparql.contains("LOAD SILENT"))
    }

    @Test
    fun `SparqlExtensionFunctionRegistry and KastorSparqlVocabulary cover built-in and custom lookup`() {
        assertTrue(SparqlExtensionFunctionRegistry.getBuiltInFunctions().isNotEmpty())
        assertTrue(SparqlExtensionFunctionRegistry.getAllFunctions().size >= Sparql12BuiltInFunctions.functions.size)
        val firstBuiltIn = Sparql12BuiltInFunctions.functions.first()
        assertTrue(SparqlExtensionFunctionRegistry.isRegistered(firstBuiltIn.iri))
        assertEquals(firstBuiltIn, SparqlExtensionFunctionRegistry.getFunction(firstBuiltIn.iri))
        assertTrue(SparqlExtensionFunctionRegistry.getFunctionsByName(firstBuiltIn.name.lowercase()).isNotEmpty())

        val customIri = "https://example.org/fn#customCoverageTest"
        val custom = SparqlExtensionFunction(
            iri = customIri,
            name = "CUSTOM_COVERAGE_TEST",
            description = "Test extension function",
            isBuiltIn = false,
        )
        SparqlExtensionFunctionRegistry.register(custom)
        assertTrue(SparqlExtensionFunctionRegistry.isRegistered(customIri))
        assertTrue(custom in SparqlExtensionFunctionRegistry.getCustomFunctions())

        assertNotNull(KastorSparqlVocabulary.Sparql12Service)
        assertNotNull(KastorSparqlVocabulary.supportedSparqlVersion)
        assertNotNull(KastorSparqlVocabulary.supportsRdfStar)
        assertNotNull(KastorSparqlVocabulary.supportsPropertyPaths)
        assertNotNull(KastorSparqlVocabulary.supportsAggregation)
        assertNotNull(KastorSparqlVocabulary.supportsSubSelect)
        assertNotNull(KastorSparqlVocabulary.supportsVersionDeclaration)
        assertEquals(Iri(KastorSparqlVocabulary.FUNCTION_NAMESPACE + "NOW"), KastorSparqlVocabulary.function("NOW"))
    }
}
