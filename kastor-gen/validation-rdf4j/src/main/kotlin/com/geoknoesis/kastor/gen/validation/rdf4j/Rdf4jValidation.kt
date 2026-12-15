// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.validation.rdf4j

import com.geoknoesis.kastor.gen.runtime.EmbeddedShapesRefusedException
import com.geoknoesis.kastor.gen.runtime.GraphStateCache
import com.geoknoesis.kastor.gen.runtime.KastorGenInternalApi
import com.geoknoesis.kastor.gen.runtime.ShaclSeverity
import com.geoknoesis.kastor.gen.runtime.ShaclViolation
import com.geoknoesis.kastor.gen.runtime.ValidationContext
import com.geoknoesis.kastor.gen.runtime.ValidationResult
import com.geoknoesis.kastor.rdf.BlankNode
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.Literal
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.RdfResource
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.RdfTriple
import com.geoknoesis.kastor.rdf.TripleTerm
import com.geoknoesis.kastor.rdf.TypedLiteral
import org.eclipse.rdf4j.model.BNode
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Statement
import org.eclipse.rdf4j.model.Triple
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.model.vocabulary.OWL
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.RDF4J
import org.eclipse.rdf4j.model.vocabulary.RDFS
import org.eclipse.rdf4j.model.vocabulary.SHACL
import org.eclipse.rdf4j.repository.RepositoryConnection
import org.eclipse.rdf4j.repository.sail.SailRepository
import org.eclipse.rdf4j.sail.memory.MemoryStore
import org.eclipse.rdf4j.sail.shacl.ShaclSail
import org.eclipse.rdf4j.sail.shacl.ShaclSailValidationException
import com.geoknoesis.kastor.rdf.VersionedRdfGraph
import java.util.concurrent.atomic.AtomicIntegerArray
import com.geoknoesis.kastor.rdf.vocab.SHACL as KSHACL
import org.eclipse.rdf4j.model.Literal as Rdf4jLiteral

/**
 * RDF4J-based SHACL validation adapter backed by [ShaclSail].
 *
 * Shapes can be supplied in two ways:
 * - **Separate shapes graph** (recommended): `Rdf4jValidation(shapesGraph)` or [fromTurtle]; the shapes are
 *   converted once at construction.
 * - **Shapes embedded in the data graph** (no-arg constructor, backward compatible): the shapes are extracted from
 *   the data graph (once per graph version). If the data graph declares no shapes the result is
 *   [ValidationResult.Ok].
 *
 * **Embedded shapes are untrusted**: they come with the data. So the no-arg validator does not run them on
 * `ShaclSail` (which has no deadline, runs SHACL-SPARQL without a sandbox and costs, for nested property shapes over
 * nodes with many values, about the number of value paths: 51 s for 4 levels of 100 values) but on the **Kastor SHACL
 * validator** (`rdf-shacl-validation`, provider `kastor`), with a deadline of 5 s per focus node and its own work
 * limits; a validation that reaches them fails with [EmbeddedShapesRefusedException]. Before that, the shapes
 * (extracted from the data graph as below) must use only SHACL Core terms without `sh:pattern`
 * (`EmbeddedShapes.ALLOWED` of `kastor-gen-runtime`) and stay within the structural caps of `EmbeddedShapesBounds`
 * (5,000 constraints once shared shapes are unfolded, 32 levels of nesting, 64 operands per logical constraint,
 * lists of 1,000 well-formed members, 20,000 SHACL statements), or [validate] fails with
 * [EmbeddedShapesRefusedException]. The two engines agree on SHACL Core, except that ShaclSail skips `sh:xone` and
 * the `*OrMore` / `zeroOrOne` paths, which the Kastor validator evaluates. The cost model, cache and locking below
 * describe the ShaclSail stores; the Kastor path keeps one prepared copy per data graph with the same change rules.
 * Only when the data is trusted, [trustingEmbeddedShapes] runs every embedded shape on ShaclSail, unchecked. Shapes
 * passed to the constructor or to [fromTurtle] are the application's own, trusted, and also run on ShaclSail: never
 * pass shapes from an untrusted source there. Neither of these two modes has a deadline, a budget or the caps
 * (ShaclSail has no cancellation API).
 *
 * ## Cost model
 * ShaclSail validates data held in its own store, so the Kastor graph is converted to RDF4J statements. The
 * validator keeps one in-memory repository per data graph, for up to [maxCachedGraphs] graphs (see
 * [GraphStateCache] for the exact rules). A graph is (re)loaded only when it is new or its content changed:
 * - Graphs that implement [VersionedRdfGraph] (`MemoryGraph`, the named graphs of the memory repository,
 *   repositories whose provider stamps its graphs) are checked in O(1) by comparing the modification stamp with the
 *   one of the loaded copy. A new handle of the same named graph (`repository.getGraph(name)` on every call) finds
 *   the copy loaded for an equal handle. When the stamp moved (it is usually repository-wide: a write to any graph
 *   of the repository moves it) the graph is read once, by one caller - concurrent callers wait for it instead of
 *   reading the graph too - and the store is kept as it is when the content of this graph turns out to be
 *   unchanged.
 * - Graphs without a stamp (wrapped external stores, SPARQL-endpoint graphs, user-defined graphs) are **read in full
 *   on every call**: `getTriples()` (one download of a remote graph) and an order-independent digest of every
 *   triple, to find out whether the loaded copy is still current. Only the conversion and the store writes are
 *   saved. Validating N nodes of such a graph with N [validate] calls therefore reads it N times; use one
 *   [validateAll] call (one read for all the nodes), or create the validator with `assumeImmutable = true` when the
 *   graphs do not change while the validator lives (a graph found again by its handle is then not read again, and
 *   changes are not detected). When such a graph changes, the copy of an equal handle is replaced in place; for
 *   handles without handle equality the copy of the previous content stays cached until it is evicted or expires
 *   (see [GraphStateCache]).
 *
 * A reload is atomic: the data, the change marker and the embedded shapes are replaced together after the store
 * transaction commits, so a failed conversion or load leaves the previous state intact.
 *
 * ## Cache size
 * The number of cached graphs defaults to [DEFAULT_MAX_CACHED_GRAPHS] and can be set per validator (constructor
 * argument) or process-wide with the system property [MAX_CACHED_GRAPHS_PROPERTY] (read when a validator is created;
 * this is how to size the validators shared by generated wrappers). When more graphs than that are validated, the
 * least recently used copy that no call is using is released. A call does not wait for the validation of another
 * graph: when every cached copy is in use, the call validates in a private temporary store that is released when
 * the call returns. At most [maxCachedGraphs] temporary stores are built that way at a time: beyond that a call
 * waits for a store to become free for a quarter of a second and then builds a private store all the same, so a
 * validation is slowed down under such a load but neither stalls nor fails (the users of the other stores may be
 * waiting for a repository lock that this very caller holds). Raise the limit when more graphs than the default are
 * validated repeatedly (each miss converts and loads the whole graph). A thread that is interrupted while it waits
 * for another caller gets a [com.geoknoesis.kastor.gen.runtime.GraphStateCacheInterruptedException] (its interrupt
 * status stays set).
 *
 * ## Locking and transactions
 * The data graph is read only while the validator holds no lock, and on the calling thread, so [validate] may be
 * called inside a repository transaction (`repository.transaction { wrapper.validate() }`) while other threads
 * validate the same graph: it validates what the calling thread reads, its uncommitted writes included, and a store
 * is only ever used for a caller whose own modification stamp it was loaded for. A thread inside its transaction is
 * never served the committed content it has changed, and no other thread is served uncommitted content.
 *
 * Each [validate] call evaluates only the shapes that target the focus node: the target declarations
 * (`sh:targetClass` including `rdfs:subClassOf` instances and implicit class targets, `sh:targetNode`,
 * `sh:targetSubjectsOf`, `sh:targetObjectsOf`) are resolved for the focus node against the loaded data, and those
 * shapes are validated with `sh:targetNode <focus>` in a transaction that is always rolled back. Shapes reached
 * through `sh:node`, `sh:property` etc. are evaluated as usual. When no shape targets the focus node the result is
 * [ValidationResult.Ok] without running the engine. Shapes with other target kinds (e.g. SPARQL-based `sh:target`)
 * are validated for all their targets and the results are filtered to the focus node.
 *
 * Calls for the same data graph are serialized on that graph's repository; calls for different graphs run
 * concurrently. [close] releases every repository (together with the loaded data); a repository that a call is
 * still using is released when that call returns. A validator is safe to share between threads.
 *
 * [validate] returns the `sh:ValidationResult`s whose `sh:focusNode` is the requested node. Engine failures other
 * than SHACL validation results are rethrown, never mapped to `Ok` or to a violation.
 *
 * Term conversion is exact (IRIs, blank node ids, language tags, datatypes). RDF4J 5.x has no literal
 * base-direction support. Directional language strings in shapes or data (including nested triple terms) are
 * rejected before loading: dropping their direction could falsely report conformance. Use JenaValidation or the
 * native SHACL validator for RDF 1.2 directional literals.
 * ShaclSail also cannot compile blank-node or triple-term `sh:hasValue` parameters; these shapes are rejected
 * before loading with the same alternatives, while blank nodes and triple terms in data remain supported.
 */
@OptIn(KastorGenInternalApi::class)
public class Rdf4jValidation private constructor(
  private val fixedShapes: List<Statement>?,
  /** Maximum number of data graphs whose converted copy is kept (one in-memory store each). */
  public val maxCachedGraphs: Int,
  /** Whether graphs without a modification stamp are assumed not to change while this validator lives. */
  public val assumeImmutable: Boolean,
  /** Whether shapes embedded in the data graph run unchecked ([trustingEmbeddedShapes]). */
  private val trustEmbeddedShapes: Boolean = false,
) : ValidationContext {

  /** Validates against SHACL shapes found in the data graph passed to [validate]. */
  public constructor() : this(null as List<Statement>?, configuredMaxCachedGraphs(), false)

  /** Validates against the SHACL shapes in [shapes] (converted once at construction). */
  public constructor(shapes: RdfGraph) : this(admitShapes(toStatements(shapes.getTriples())), configuredMaxCachedGraphs(), false)

  /**
   * Validates against the SHACL shapes in [shapes] (or, when null, those embedded in the data graph), keeping the
   * converted copies of at most [maxCachedGraphs] data graphs.
   *
   * @throws IllegalArgumentException when [maxCachedGraphs] is less than 1
   */
  public constructor(shapes: RdfGraph?, maxCachedGraphs: Int) : this(shapes, maxCachedGraphs, false)

  /**
   * Validates against the SHACL shapes in [shapes] (or, when null, those embedded in the data graph).
   *
   * @param maxCachedGraphs maximum number of data graphs whose converted copy is kept (by default the configured
   *   size, see [MAX_CACHED_GRAPHS_PROPERTY])
   * @param assumeImmutable the caller guarantees that data graphs **without a modification stamp** do not change
   *   while this validator lives: such a graph, once loaded, is not read again when it is passed again (the same
   *   graph object, or a handle equal to it), instead of being read in full on every call to detect changes. A
   *   change of such a graph is then **not detected**: results keep describing the content first seen. Graphs with
   *   a modification stamp are still checked on every call.
   * @throws IllegalArgumentException when [maxCachedGraphs] is less than 1
   */
  public constructor(shapes: RdfGraph? = null, maxCachedGraphs: Int = configuredMaxCachedGraphs(), assumeImmutable: Boolean) :
    this(shapes?.let { admitShapes(toStatements(it.getTriples())) }, maxCachedGraphs, assumeImmutable)

  /** Test hook: runs inside the load transaction, before commit (to simulate a store failure). */
  @Volatile internal var beforeLoadCommit: (() -> Unit)? = null
  /** Test hook: creates the store of a data graph. */
  @Volatile internal var repositoryFactory: () -> SailRepository = ::newRepository
  /** Test hook: called for every event of the cache, on the validating thread. */
  @Volatile internal var onCacheEvent: ((GraphStateCache.Event) -> Unit)? = null

  private val events = AtomicIntegerArray(GraphStateCache.Event.entries.size)

  /**
   * The converted copy of one data graph: its store and the shapes embedded in the data. A reload updates it in
   * place (under the cache entry lock, which also guards [embeddedShapes]).
   */
  private class Store(val repository: SailRepository, var embeddedShapes: ShapeIndex?)

  private val cache = GraphStateCache<Store>(
    maxEntries = maxCachedGraphs,
    exclusive = true,
    load = ::load,
    release = { it.repository.shutDown() },
    owner = "Rdf4jValidation",
    settings = GraphStateCache.Settings(assumeImmutable = assumeImmutable, probe = ::probe),
  )

  private fun probe(event: GraphStateCache.Event) {
    events.incrementAndGet(event.ordinal)
    onCacheEvent?.invoke(event)
  }

  /** Untrusted embedded shapes run on the Kastor SHACL validator, under a deadline ([Rdf4jNativeEmbedded]). */
  private val native: Rdf4jNativeEmbedded? = if (fixedShapes != null || trustEmbeddedShapes) null else
    Rdf4jNativeEmbedded(maxCachedGraphs, assumeImmutable, ::probe, ::toStatements, ::extractEmbeddedShapes, ::toResult)

  /** Test hook: number of content digests computed. */
  internal val digestCount: Int get() = events.get(GraphStateCache.Event.DIGEST.ordinal)
  /** Test hook: number of graphs converted and loaded into a store. */
  internal val loadCount: Int get() = events.get(GraphStateCache.Event.LOAD.ordinal)
  /** Test hook: number of validations that ran in a private temporary store. */
  internal val temporaryStoreCount: Int get() = events.get(GraphStateCache.Event.TEMPORARY.ordinal)
  /** Test hook: number of times the content of a data graph was read. */
  internal val readCount: Int get() = events.get(GraphStateCache.Event.GRAPH_READ.ordinal)
  private val fixedShapeIndex: ShapeIndex? by lazy(LazyThreadSafetyMode.PUBLICATION) {
    fixedShapes?.let { ShapeIndex(it) }
  }

  public companion object {
    private val vf = SimpleValueFactory.getInstance()
    private val TARGET_PREDICATES: Set<IRI> =
      setOf(SHACL.TARGET_CLASS, SHACL.TARGET_NODE, SHACL.TARGET_SUBJECTS_OF, SHACL.TARGET_OBJECTS_OF)
    private const val MAX_SHAPE_ANCESTOR_DEPTH = 16

    /** Default maximum number of data graphs whose converted copy is kept (one in-memory store each). */
    public const val DEFAULT_MAX_CACHED_GRAPHS: Int = 16

    /**
     * System property that overrides [DEFAULT_MAX_CACHED_GRAPHS] for validators created without an explicit size: a
     * positive integer. Any other value (`0`, `abc`) is reported once with a WARN log entry (`System.Logger`
     * `com.geoknoesis.kastor.gen.runtime.GraphStateCache`) and the default is used.
     */
    public const val MAX_CACHED_GRAPHS_PROPERTY: String = "kastor.validation.rdf4j.maxCachedGraphs"

    private fun configuredMaxCachedGraphs(): Int =
      GraphStateCache.configuredMaxEntries(MAX_CACHED_GRAPHS_PROPERTY, DEFAULT_MAX_CACHED_GRAPHS)

    /** Creates a validator from SHACL shapes written in Turtle using the RDF4J provider directly when registered. */
    @JvmStatic
    public fun fromTurtle(shapesTurtle: String): Rdf4jValidation {
      val provider = com.geoknoesis.kastor.rdf.RdfProviderRegistry.getProvider("rdf4j")
      val graph = provider?.parseGraph(shapesTurtle.byteInputStream(), "TURTLE") ?: Rdf.parse(shapesTurtle, "TURTLE")
      return Rdf4jValidation(graph)
    }

    /**
     * A validator of the shapes embedded in the data graph that runs **every** shape, SHACL-SPARQL and `sh:pattern`
     * included, without a sandbox or a deadline (see the class documentation). Use it only for data graphs from a
     * trusted source: a data graph can then make the validator send requests to any host and run for ever.
     *
     * @throws IllegalArgumentException when [maxCachedGraphs] is less than 1
     */
    @JvmStatic
    @JvmOverloads
    public fun trustingEmbeddedShapes(maxCachedGraphs: Int = configuredMaxCachedGraphs(), assumeImmutable: Boolean = false): Rdf4jValidation =
      Rdf4jValidation(null, maxCachedGraphs, assumeImmutable, trustEmbeddedShapes = true)

    internal fun toStatements(triples: List<RdfTriple>): List<Statement> =
      triples.map { t -> vf.createStatement(toResource(t.subject), vf.createIRI(t.predicate.value), toValue(t.obj)) }

    private fun admitShapes(statements: List<Statement>): List<Statement> {
      require(statements.none { it.predicate == SHACL.HAS_VALUE && (it.`object` is BNode || it.`object` is Triple) }) {
        "RDF4J SHACL validation does not support blank-node or triple-term sh:hasValue parameters; use JenaValidation or the native SHACL validator"
      }
      return statements
    }

    private fun toResource(term: RdfTerm): Resource = when (term) {
      is Iri -> vf.createIRI(term.value)
      is BlankNode -> vf.createBNode(term.id.removePrefix("_:"))
      else -> throw IllegalArgumentException("Expected an IRI or blank node, got: $term")
    }

    private fun toValue(term: RdfTerm): Value = when (term) {
      is Iri, is BlankNode -> toResource(term)
      is LangString -> {
        require(term.direction == null) {
          "RDF4J SHACL validation does not support literal base direction; use JenaValidation or the native SHACL validator"
        }
        vf.createLiteral(term.lexical, term.lang)
      }
      is Literal -> vf.createLiteral(term.lexical, vf.createIRI(term.datatype.value))
      is TripleTerm -> vf.createTriple(toResource(term.triple.subject), vf.createIRI(term.triple.predicate.value), toValue(term.triple.obj))
      else -> throw IllegalArgumentException("Cannot convert $term to an RDF4J value")
    }

    private fun toTerm(value: Value): RdfTerm = when (value) {
      is IRI -> Iri(value.stringValue())
      is BNode -> BlankNode(value.id)
      is Rdf4jLiteral -> {
        val lang = value.language.orElse(null)
        if (lang != null) {
          LangString(value.label, lang)
        } else {
          val datatype = Iri(value.datatype.stringValue())
          runCatching { Literal(value.label, datatype) }.getOrElse { TypedLiteral(value.label, datatype) }
        }
      }
      is Triple -> TripleTerm(RdfTriple(toTerm(value.subject) as RdfResource, Iri(value.predicate.stringValue()), toTerm(value.`object`)))
      else -> throw IllegalStateException("Unsupported RDF4J value in SHACL report: $value")
    }

    private fun newRepository(): SailRepository {
      val sail = ShaclSail(MemoryStore()).apply {
        // Report every result rather than the engine's default per-constraint cap.
        validationResultsLimitTotal = -1
        validationResultsLimitPerConstraint = -1
      }
      return SailRepository(sail).apply { init() }
    }

    /** Shape statements embedded in a data graph: everything reachable from node/property shapes and targets. */
    internal fun extractEmbeddedShapes(statements: List<Statement>): List<Statement> {
      val bySubject = statements.groupBy { it.subject }
      val roots = statements.filter { st ->
        st.predicate in TARGET_PREDICATES ||
          (st.predicate == RDF.TYPE && (st.`object` == SHACL.NODE_SHAPE || st.`object` == SHACL.PROPERTY_SHAPE))
      }.map { it.subject }
      if (roots.isEmpty()) return emptyList()
      val seen = LinkedHashSet<Resource>()
      val pending = ArrayDeque(roots)
      val result = ArrayList<Statement>()
      while (pending.isNotEmpty()) {
        val subject = pending.removeFirst()
        if (!seen.add(subject)) continue
        bySubject[subject].orEmpty().forEach { st ->
          result += st
          val obj = st.`object`
          // Follow nested shape structure (blank nodes, IRI-named RDF lists, referenced shapes), not data IRIs such as targets.
          if (obj is BNode || (obj is IRI && st.predicate != SHACL.TARGET_NODE && st.predicate != SHACL.TARGET_CLASS &&
              st.predicate != RDF.TYPE && bySubject[obj]?.any {
                it.predicate.namespace == SHACL.NAMESPACE || it.predicate == RDF.FIRST || it.predicate == RDF.REST
              } == true)
          ) {
            pending += obj
          }
        }
      }
      return result
    }
  }

  /** Number of data graphs currently cached (for tests). */
  internal fun cachedGraphCount(): Int = cache.size

  /** Shapes with their target declarations, indexed once. */
  private class ShapeIndex(val statements: List<Statement>) {
    val model: Model = LinkedHashModel(statements)
    val targets: Map<Resource, List<Statement>> = statements.filter { it.predicate in TARGET_PREDICATES }.groupBy { it.subject }
    /** Node shapes that are also classes: SHACL implicit class targets. */
    val implicitClassTargets: Set<Resource> = statements
      .filter { it.predicate == RDF.TYPE && (it.`object` == RDFS.CLASS || it.`object` == OWL.CLASS) }
      .map { it.subject }
      .filter { model.contains(it, RDF.TYPE, SHACL.NODE_SHAPE) }
      .toSet()
    /** Target kinds this adapter cannot resolve per focus node (e.g. SPARQL-based sh:target). */
    val hasOtherTargets: Boolean = statements.any { it.predicate == SHACL.TARGET_PROP }
    /** Shape statements without target declarations. */
    val untargeted: List<Statement> = statements.filterNot { st ->
      st.predicate in TARGET_PREDICATES ||
        (st.subject in implicitClassTargets && st.predicate == RDF.TYPE && (st.`object` == RDFS.CLASS || st.`object` == OWL.CLASS))
    }
  }

  override fun validate(data: RdfGraph, focus: RdfTerm): ValidationResult {
    val focusValue = toFocusValue(focus)
    native?.let { return it.validateAll(data, mapOf(focus to focusValue)).getValue(focus) }
    // The cache reads the data graph before it takes the graph's entry lock; the block only uses the store.
    return cache.use(data) { store -> validateLoaded(store, focusValue) }
  }

  /**
   * Validates every node of [focuses] against one state of [data]: the graph is checked for changes (and, without a
   * modification stamp, read) once for all of them. Calls for the same data graph wait until the batch is done.
   */
  override fun validateAll(data: RdfGraph, focuses: Collection<RdfTerm>): Map<RdfTerm, ValidationResult> {
    val values = LinkedHashMap<RdfTerm, Resource>()
    focuses.forEach { focus -> if (focus !in values) values[focus] = toFocusValue(focus) }
    if (values.isEmpty()) return emptyMap()
    native?.let { return it.validateAll(data, values) }
    return cache.use(data) { store -> values.mapValuesTo(LinkedHashMap()) { (_, value) -> validateLoaded(store, value) } }
  }

  private fun toFocusValue(focus: RdfTerm): Resource {
    if (focus !is Iri && focus !is BlankNode) {
      throw IllegalArgumentException("SHACL focus node must be an IRI or blank node, got: $focus")
    }
    return toResource(focus)
  }

  /**
   * Loads a snapshot of a data graph into [previous]'s store (or a new one). The statements are converted and
   * indexed first and the store content is replaced in one transaction, so a failure at any step leaves the
   * previously loaded data and shapes in place.
   */
  private fun load(triples: List<RdfTriple>, previous: Store?): Store {
    val statements = toStatements(triples)
    val newShapes = if (fixedShapes == null) ShapeIndex(admitShapes(admitEmbedded(extractEmbeddedShapes(statements)))) else null
    val repo = previous?.repository ?: repositoryFactory()
    try {
      repo.connection.use { connection ->
        connection.begin()
        try {
          connection.clear()
          connection.add(statements)
          beforeLoadCommit?.invoke()
          connection.commit()
        } catch (e: Throwable) {
          if (connection.isActive) connection.rollback()
          throw e
        }
      }
    } catch (e: Throwable) {
      if (previous == null) {
        try {
          repo.shutDown()
        } catch (shutdownFailure: Throwable) {
          e.addSuppressed(shutdownFailure)
        }
      }
      throw e
    }
    // Only after the commit: the embedded shapes change together with the data.
    return previous?.also { it.embeddedShapes = newShapes } ?: Store(repo, newShapes)
  }

  /** [shapes] embedded in a data graph, refused unless this validator trusts the data ([Rdf4jEmbeddedShapes]). */
  private fun admitEmbedded(shapes: List<Statement>): List<Statement> {
    if (!trustEmbeddedShapes) Rdf4jEmbeddedShapes.requireAdmissible(shapes)
    return shapes
  }

  /** Validates [focusValue] against the data loaded in [store]; runs under the store's cache entry lock. */
  private fun validateLoaded(store: Store, focusValue: Resource): ValidationResult {
    val repo = store.repository
    val shapes = fixedShapeIndex ?: store.embeddedShapes ?: return ValidationResult.Ok
    if (shapes.statements.isEmpty()) return ValidationResult.Ok

    return repo.connection.use { connection ->
      if (shapes.hasOtherTargets) {
        validateIn(connection, shapes.statements, focusValue, shapes.model)
      } else {
        val targeting = targetingShapes(connection, shapes, focusValue)
        if (targeting.isEmpty()) {
          ValidationResult.Ok
        } else {
          val restricted = if (focusValue is BNode) {
            // RDF4J does not accept a blank node as sh:targetNode: keep the selected shapes' own target
            // declarations (other shapes stay untargeted) and filter the report to the focus node.
            shapes.untargeted + shapes.statements.filter { st ->
              st.subject in targeting && (st.predicate in TARGET_PREDICATES ||
                (st.subject in shapes.implicitClassTargets && st.predicate == RDF.TYPE))
            }
          } else {
            shapes.untargeted + targeting.map { vf.createStatement(it, SHACL.TARGET_NODE, focusValue) }
          }
          validateIn(connection, restricted, focusValue, shapes.model)
        }
      }
    }
  }

  /**
   * Releases the repositories and the data loaded into them. A repository that a [validate] call is still using is
   * released when that call returns (this method does not wait for it). Every repository is released even when one
   * fails to shut down; the first failure is then thrown with the others suppressed.
   */
  override fun close() {
    var firstFailure: Throwable? = null
    try { native?.close() } catch (e: Throwable) { firstFailure = e }
    try { cache.close() } catch (e: Throwable) {
      if (firstFailure == null) firstFailure = e else if (firstFailure !== e) firstFailure.addSuppressed(e)
    }
    firstFailure?.let { throw it }
  }

  /** The shapes whose target declarations select [focus] in the loaded data. */
  private fun targetingShapes(connection: RepositoryConnection, shapes: ShapeIndex, focus: Resource): Set<Resource> {
    val types by lazy(LazyThreadSafetyMode.NONE) { instanceTypes(connection, focus) }
    val result = LinkedHashSet<Resource>()
    shapes.targets.forEach { (shape, declarations) ->
      val selected = declarations.any { st ->
        val target = st.`object`
        when (st.predicate) {
          SHACL.TARGET_NODE -> target == focus
          SHACL.TARGET_CLASS -> target in types
          SHACL.TARGET_SUBJECTS_OF -> target is IRI && connection.hasStatement(focus, target, null, false)
          SHACL.TARGET_OBJECTS_OF -> target is IRI && connection.hasStatement(null, target, focus, false)
          else -> false
        }
      }
      if (selected) result += shape
    }
    shapes.implicitClassTargets.forEach { if (it in types) result += it }
    return result
  }

  /** `rdf:type`s of [focus] and their transitive `rdfs:subClassOf` superclasses (ShaclSail's RDFS reasoning). */
  private fun instanceTypes(connection: RepositoryConnection, focus: Resource): Set<Value> {
    val seen = LinkedHashSet<Value>()
    val pending = ArrayDeque<Value>()
    connection.getStatements(focus, RDF.TYPE, null, false).use { result -> result.forEach { pending += it.`object` } }
    while (pending.isNotEmpty()) {
      val type = pending.removeFirst()
      if (!seen.add(type) || type !is Resource) continue
      connection.getStatements(type, RDFS.SUBCLASSOF, null, false).use { result -> result.forEach { pending += it.`object` } }
    }
    return seen
  }

  private fun validateIn(
    connection: RepositoryConnection,
    shapes: List<Statement>,
    focus: Resource,
    shapesModel: Model,
  ): ValidationResult {
    connection.begin()
    try {
      connection.add(shapes, RDF4J.SHACL_SHAPE_GRAPH)
      connection.prepare()
      return ValidationResult.Ok
    } catch (e: Exception) {
      val validationFailure = generateSequence<Throwable>(e) { it.cause }
        .firstOrNull { it is ShaclSailValidationException } as ShaclSailValidationException?
        ?: throw e
      return toResult(validationFailure.validationReportAsModel(), focus, shapesModel)
    } finally {
      if (connection.isActive) connection.rollback()
    }
  }

  internal fun toResult(report: Model, focus: Resource, shapes: Model): ValidationResult {
    val items = report.filter(null, SHACL.RESULT, null).objects()
      .filterIsInstance<Resource>()
      .filter { first(report, it, SHACL.FOCUS_NODE) == focus }
      .map { toViolation(report, it, shapes) }
    return if (items.isEmpty()) ValidationResult.Ok else ValidationResult.Violations(items)
  }

  private fun toViolation(report: Model, result: Resource, shapes: Model): ShaclViolation {
    val source = first(report, result, SHACL.SOURCE_SHAPE) as? Resource
    val component = first(report, result, SHACL.SOURCE_CONSTRAINT_COMPONENT) as? IRI
    val message = source?.let { first(shapes, it, SHACL.MESSAGE) as? Rdf4jLiteral }?.label
      ?: (first(report, result, SHACL.RESULT_MESSAGE) as? Rdf4jLiteral)?.label?.takeIf { it.isNotBlank() }
      ?: "SHACL constraint ${component?.localName ?: "violation"} failed"
    return ShaclViolation(
      focusNode = toTerm(first(report, result, SHACL.FOCUS_NODE)!!) as RdfResource,
      shapeIri = source?.let { resolveShapeIri(shapes, it) } ?: KSHACL.Shape,
      constraintIri = component?.let { Iri(it.stringValue()) } ?: KSHACL.ConstraintComponent,
      path = (first(report, result, SHACL.RESULT_PATH) as? IRI)?.let { Iri(it.stringValue()) },
      actualValue = first(report, result, SHACL.VALUE)?.let(::toTerm),
      expectedValue = if (source != null && component != null) parameterValue(shapes, source, component) else null,
      message = message,
      severity = when (first(report, result, SHACL.RESULT_SEVERITY)) {
        SHACL.WARNING -> ShaclSeverity.Warning
        SHACL.INFO -> ShaclSeverity.Info
        else -> ShaclSeverity.Violation
      },
    )
  }

  private fun first(model: Model, subject: Resource, predicate: IRI): Value? =
    model.filter(subject, predicate, null).objects().firstOrNull()

  private fun resolveShapeIri(shapes: Model, shape: Resource): Iri? {
    if (shape is IRI) return Iri(shape.stringValue())
    val seen = HashSet<Resource>()
    var frontier = listOf(shape)
    repeat(MAX_SHAPE_ANCESTOR_DEPTH) {
      val next = ArrayList<Resource>()
      for (node in frontier) if (seen.add(node)) {
        for (subject in shapes.filter(null, null, node).subjects()) {
          if (subject is IRI) return Iri(subject.stringValue())
          next.add(subject)
        }
      }
      if (next.isEmpty()) return null
      frontier = next
    }
    return null
  }

  private fun parameterValue(shapes: Model, shape: Resource, component: IRI): RdfTerm? {
    val local = component.localName.removeSuffix("ConstraintComponent")
    if (local.isEmpty() || local == component.localName) return null
    val parameter = vf.createIRI(SHACL.NAMESPACE, local.replaceFirstChar { it.lowercaseChar() })
    return first(shapes, shape, parameter)?.takeUnless { it is BNode }?.let(::toTerm)
  }
}
