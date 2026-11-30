// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.holon

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.RDF
import com.geoknoesis.kastor.rdf.vocab.RDFH
import com.geoknoesis.kastor.rdf.vocab.SHACL
import org.junit.jupiter.api.Test
import kotlin.test.*

class HolonHardeningRegressionTest {

  @Test fun `fromDataset decodes skolemized blank-node graph names back to BlankNode keys`() {
    val trig = """
      @prefix rdfh: <${RDFH.namespace}> .
      @prefix ex: <https://example.org/> .
      ex:H a rdfh:Holon ; rdfh:contentGraph _:g1 .
      _:g1 { ex:s ex:p "inside-blank-graph" . }
    """.trimIndent()
    Rdf.memory().use { repo ->
      Rdf.parseDataset(repo, trig.byteInputStream(), RdfFormat.TRIG)
      val ctx = HolonContext.fromDataset(repo)
      val resolved = ctx.resolve(Iri("https://example.org/H"))
      assertEquals(1, resolved.graph.size())
      assertTrue(ctx.namedGraphs.keys.any { it is BlankNode })
      assertTrue(
        RdfTriple(Iri("https://example.org/s"), Iri("https://example.org/p"), string("inside-blank-graph")) in
          resolved.graph.getTriples(),
      )
    }
  }

  @Test fun `empty attributed holon succeeds on repository that retains empty named graphs`() {
    val a = ex("EmptyA")
    val result = HolonContext.of(HolonGraph(registrations(a))).resolve(a)
    result.asDataset(attributed = true, repositoryFactory = { Rdf.repository { providerId = "memory" } }).use { ds ->
      assertTrue(ds.hasNamedGraph(a))
      assertEquals(0, ds.getNamedGraph(a)?.size())
      assertEquals(0, ds.defaultGraph.size())
    }
  }

  @Test fun `repeated holon validations reuse cached validator cleanly`() {
    val a = ex("A")
    val shapesIri = ex("Shapes")
    val prop = BlankNode("p")
    val shapes = g(
      t(ex("S"), RDF.type, SHACL.NodeShape),
      t(ex("S"), SHACL.targetClass, ex("Thing")),
      t(ex("S"), SHACL.property, prop),
      t(prop, SHACL.path, ex("name")),
      t(prop, SHACL.minCount, 1.toLiteral()),
    )
    val ctx = HolonContext.of(
      HolonGraph(registrations(a) + t(a, RDFH.importsShapes, shapesIri)),
      mapOf(a to g(t(ex("x"), RDF.type, ex("Thing")), t(ex("x"), ex("name"), string("ok")))),
    )
    repeat(3) {
      assertTrue(ctx.validate(a, mapOf(shapesIri to shapes)).report.isValid)
    }
  }

  @Test fun `fromDataset works on non-transactional RdfRepository without calling readTransaction`() {
    val a = ex("NoTx")
    Rdf.memory().use { backing ->
      backing.editDefaultGraph().addTriples(registrations(a))
      backing.editGraph(a).addTriple(t(ex("s"), ex("p"), string("ok")))
      val nonTx = object : RdfRepository by backing {
        override fun getCapabilities(): ProviderCapabilities =
          backing.getCapabilities().copy(supportsTransactions = false)
        override fun transaction(operations: RdfRepository.() -> Unit): Unit =
          throw UnsupportedOperationException("Transactions are not supported")
        override fun readTransaction(operations: RdfRepository.() -> Unit): Unit =
          throw UnsupportedOperationException("Read transactions are not supported")
      }
      val ctx = HolonContext.fromDataset(nonTx)
      val resolved = ctx.resolve(a)
      assertEquals(1, resolved.graph.size())
      assertTrue(t(ex("s"), ex("p"), string("ok")) in resolved.graph.getTriples())
    }
  }
}
