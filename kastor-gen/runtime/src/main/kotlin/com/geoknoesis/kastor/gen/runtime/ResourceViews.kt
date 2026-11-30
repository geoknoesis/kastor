// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime

import com.geoknoesis.kastor.rdf.MutableRdfGraph
import com.geoknoesis.kastor.rdf.GraphRef
import com.geoknoesis.kastor.rdf.SourceTrackedGraph
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfRepository
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import kotlin.reflect.KClass

/**
 * Live access wrapper for repository + graph, used by resource views.
 */
public interface GraphAccess {
  public val graph: RdfGraph
  public val editor: MutableRdfGraph
  public val repository: RdfRepository

  public fun <T> read(block: RdfRepository.() -> T): T = repository.block()
}

public data class DefaultGraphAccess(
  override val repository: RdfRepository,
  override val graph: RdfGraph = repository.defaultGraph,
  override val editor: MutableRdfGraph = editorFor(graph)
) : GraphAccess

public data class ResourceContext(
  public val uri: RdfResource,
  public val access: GraphAccess
)

public interface ResourceViewFactory {
  public fun <T : Any> createView(
    iface: KClass<T>,
    context: ResourceContext
  ): T
}

public object ResourceViews : ResourceViewFactory {
  override fun <T : Any> createView(
    iface: KClass<T>,
    context: ResourceContext
  ): T {
    return OntoMapper.materialize(RdfRef(context.uri, context.access.graph), iface.java)
  }

  public fun <T : Any> createValidatedView(iface: KClass<T>, context: ResourceContext, validation: ValidationContext): T {
    return OntoMapper.materializeValidated(RdfRef(context.uri, context.access.graph), iface.java, validation)
  }
}

/**
 * Runtime resource handle for creating typed views with live graph access.
 */
public interface Resource {
  public val uri: RdfResource
  public val access: GraphAccess

  public val graph: RdfGraph
    get() = access.graph
  public val editor: MutableRdfGraph
    get() = access.editor
  public val repository: RdfRepository
    get() = access.repository

  public fun <T : Any> `as`(iface: KClass<T>): T =
    ResourceViews.createView(iface, ResourceContext(uri, access))

  public fun <T : Any> asValidated(iface: KClass<T>, validation: ValidationContext): T =
    ResourceViews.createValidatedView(iface, ResourceContext(uri, access), validation)

  /** All predicates for this subject, using the backend pattern index. */
  public fun predicates(): Set<Iri> =
    graph.find(uri).asSequence()
      .map { it.predicate }
      .toSet()

  public fun values(pred: Iri): List<RdfTerm> =
    graph.find(uri, pred).asSequence()
      .map { it.obj }
      .toList()

  public fun literals(pred: Iri): List<Literal> =
    values(pred).mapNotNull { it as? Literal }

  public fun strings(pred: Iri): List<String> =
    literals(pred).map { it.lexical }

  public fun iris(pred: Iri): List<Iri> =
    values(pred).mapNotNull { it as? Iri }

  public fun properties(): Map<Iri, List<RdfTerm>> =
    graph.find(uri).asSequence()
      .groupBy({ it.predicate }, { it.obj })

  public fun setLiteral(pred: Iri, value: Literal): Unit = setValues(pred, listOf(value))
  public fun setLiteral(pred: Iri, value: String): Unit = setValues(pred, listOf(Literal(value)))
  public fun setLiteral(pred: Iri, value: Int): Unit = setValues(pred, listOf(Literal(value)))
  public fun setLiteral(pred: Iri, value: Double): Unit = setValues(pred, listOf(Literal(value)))
  public fun setLiteral(pred: Iri, value: Boolean): Unit = setValues(pred, listOf(Literal(value)))

  public fun setResource(pred: Iri, value: RdfResource): Unit = setValues(pred, listOf(value))

  /**
   * Replaces the values of [pred] with [values] in one atomic edit of [editor]: readers never see the predicate
   * without values, and a failure restores the old ones. An [editor] that is not an
   * [com.geoknoesis.kastor.rdf.AtomicMutableRdfGraph] is rejected before any change.
   */
  public fun setValues(pred: Iri, values: List<RdfTerm>) {
    editor.replaceValues(uri, pred, values.map { RdfTriple(uri, pred, it) })
  }

  public fun addValue(pred: Iri, value: RdfTerm) {
    editor.addTriple(RdfTriple(uri, pred, value))
  }

  public fun removeValue(pred: Iri, value: RdfTerm): Boolean {
    return editor.removeTriple(RdfTriple(uri, pred, value))
  }

  public fun clear(pred: Iri): Boolean {
    val toRemove = editor.find(uri, pred)
    if (toRemove.isEmpty()) return false
    return editor.removeTriples(toRemove)
  }
}

public data class ResourceRef(
  override val uri: RdfResource,
  override val access: GraphAccess
) : Resource

public fun resource(uri: RdfResource, access: GraphAccess): Resource = ResourceRef(uri, access)

public fun RdfRepository.resource(
  uri: RdfResource,
  graph: RdfGraph = defaultGraph,
  editor: MutableRdfGraph = editorFor(graph)
): Resource =
  ResourceRef(uri, DefaultGraphAccess(this, graph, editor))

/** Select the editor of the graph actually being read, including references to named graphs. */
private fun editorFor(graph: RdfGraph): MutableRdfGraph {
  if (graph is MutableRdfGraph) return graph
  if (graph is SourceTrackedGraph) {
    graph.sourceRepository?.let { repository ->
      return graph.sourceGraphName?.let(repository::editGraph) ?: repository.editDefaultGraph()
    }
  }
  if (graph is GraphRef) return editorFor(graph.getReferencedGraph())
  throw IllegalArgumentException("The selected graph has no editor; supply an explicit editor")
}

public inline fun <reified T : Any> Resource.asType(): T =
  `as`(T::class)

public inline fun <reified T : Any> Resource.asValidatedType(validation: ValidationContext): T =
  asValidated(T::class, validation)













