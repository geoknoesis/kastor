// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

import com.geoknoesis.kastor.rdf.Dataset
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.RdfGraph

/** Compile-cache digest algorithm (architecture §9.3). */
public enum class ShapesDigestMode {
    /** Deterministic structural digest of the shapes triples: the only implemented mode. */
    SHAPES_STRUCTURAL_DIGEST_V1,

    /**
     * Not implemented: RDF dataset canonicalization (RDFC-1.0) of the shapes graph was planned and never built.
     * Selecting it makes every validation fail with a [ShaclValidationException] ("not implemented"); nothing is
     * validated. Use [SHAPES_STRUCTURAL_DIGEST_V1].
     */
    @Deprecated("Not implemented: every validation fails. Use SHAPES_STRUCTURAL_DIGEST_V1. It is kept for binary compatibility and will be removed.")
    SHAPES_RDF_CANONICAL_DIGEST,
}

/** Handling of recognised SHACL features that the native engine cannot evaluate (see [ValidationConfig.unsupportedFeatures]). */
public enum class UnsupportedFeatureHandling {
    /** Fail with [ShaclValidationException] ("Unsupported SHACL feature ..."). */
    FAIL,
    /** Ignore the construct and add a [ValidationWarning] to the report. */
    IGNORE_WITH_WARNING,
}

/** Policy when per-focus buffers overflow in streaming mode (architecture §9.4). */
public enum class StreamingBufferPolicy {
    BATCH_FALLBACK,
    SKIP_WITH_WARNING,
}

/**
 * Shape graph compile cache (architecture §9.3).
 *
 * When [shapesGraphVersion] is set, the native engine verifies the structural digest
 * against the last compiled entry; mismatch raises [StaleShapesGraphTagException].
 */
public class CacheConfig(
    public val shapesGraphVersion: String? = null,
    public val shapesDigestMode: ShapesDigestMode = ShapesDigestMode.SHAPES_STRUCTURAL_DIGEST_V1,
) {
    public fun copy(
        shapesGraphVersion: String? = this.shapesGraphVersion,
        shapesDigestMode: ShapesDigestMode = this.shapesDigestMode,
    ): CacheConfig = CacheConfig(shapesGraphVersion = shapesGraphVersion, shapesDigestMode = shapesDigestMode)

    public override fun equals(other: Any?): Boolean =
        this === other || (other is CacheConfig && shapesGraphVersion == other.shapesGraphVersion && shapesDigestMode == other.shapesDigestMode)

    public override fun hashCode(): Int = java.util.Objects.hash(shapesGraphVersion, shapesDigestMode)

    public override fun toString(): String =
        "CacheConfig(shapesGraphVersion=$shapesGraphVersion, shapesDigestMode=$shapesDigestMode)"

    /** Returns a mutable [Builder] initialized from this cache configuration. */
    public fun toBuilder(): Builder = Builder(this)

    /** ABI-safe fluent builder for [CacheConfig]. */
    public class Builder public constructor(source: CacheConfig = CacheConfig()) {
        private var shapesGraphVersion: String? = source.shapesGraphVersion
        private var shapesDigestMode: ShapesDigestMode = source.shapesDigestMode

        /** Sets the optional shapes graph version tag for stale-cache detection. */
        public fun shapesGraphVersion(value: String?): Builder = apply { shapesGraphVersion = value }

        /** Sets the shapes digest algorithm. */
        public fun shapesDigestMode(value: ShapesDigestMode): Builder = apply { shapesDigestMode = value }

        /** Builds an immutable [CacheConfig]. */
        public fun build(): CacheConfig = CacheConfig(
            shapesGraphVersion = shapesGraphVersion,
            shapesDigestMode = shapesDigestMode,
        )
    }

    public companion object {
        /** Returns a fresh [Builder] with default cache settings. */
        @JvmStatic
        public fun builder(): Builder = Builder()
    }
}

/**
 * `owl:imports` closure on the shapes graph (architecture §9.2).
 *
 * With [resolveOwlImports], the native engine follows `owl:imports` of the shapes graph up to [maxImportDepth] levels,
 * **offline**: an import is resolved when [DatasetValidationConfig.auxiliaryGraphs] has a graph for its IRI. An import
 * that is not resolved, or that lies beyond [maxImportDepth], is skipped and reported as a report-level
 * [ValidationWarning] (`ksh:warning` in RDF; see [ValidationConfig.includeWarnings]): the shapes it would contribute
 * are not validated.
 */
public class ImportConfig(
    public val resolveOwlImports: Boolean = false,
    public val maxImportDepth: Int = 32,
    /**
     * Fetching imports over the network was planned and never implemented: nothing is ever fetched. The only effect
     * of `true` is that an import without a graph in [DatasetValidationConfig.auxiliaryGraphs] makes validation fail
     * with a [ShapesGraphAccessException] instead of being skipped with a warning.
     */
    @Deprecated("Network fetch is not implemented: true only turns an unresolved import into a ShapesGraphAccessException. It is kept for binary compatibility and will be removed.")
    public val allowImportFetch: Boolean = false,
) {
    @Suppress("DEPRECATION")
    public fun copy(
        resolveOwlImports: Boolean = this.resolveOwlImports,
        maxImportDepth: Int = this.maxImportDepth,
        allowImportFetch: Boolean = this.allowImportFetch,
    ): ImportConfig = ImportConfig(
        resolveOwlImports = resolveOwlImports,
        maxImportDepth = maxImportDepth,
        allowImportFetch = allowImportFetch,
    )

    @Suppress("DEPRECATION")
    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ImportConfig &&
                resolveOwlImports == other.resolveOwlImports &&
                maxImportDepth == other.maxImportDepth &&
                allowImportFetch == other.allowImportFetch
            )

    @Suppress("DEPRECATION")
    public override fun hashCode(): Int = java.util.Objects.hash(resolveOwlImports, maxImportDepth, allowImportFetch)

    @Suppress("DEPRECATION")
    public override fun toString(): String =
        "ImportConfig(resolveOwlImports=$resolveOwlImports, maxImportDepth=$maxImportDepth, allowImportFetch=$allowImportFetch)"
}

/**
 * Streaming / buffering controls (architecture §9.4). No engine implements streaming validation.
 */
public class StreamingConfigExtension(
    public val maxPerFocusBuffer: Int = 10_000,
    public val streamingBufferPolicy: StreamingBufferPolicy = StreamingBufferPolicy.BATCH_FALLBACK,
) {
    public fun copy(
        maxPerFocusBuffer: Int = this.maxPerFocusBuffer,
        streamingBufferPolicy: StreamingBufferPolicy = this.streamingBufferPolicy,
    ): StreamingConfigExtension = StreamingConfigExtension(
        maxPerFocusBuffer = maxPerFocusBuffer,
        streamingBufferPolicy = streamingBufferPolicy,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is StreamingConfigExtension &&
                maxPerFocusBuffer == other.maxPerFocusBuffer &&
                streamingBufferPolicy == other.streamingBufferPolicy
            )

    public override fun hashCode(): Int = java.util.Objects.hash(maxPerFocusBuffer, streamingBufferPolicy)

    public override fun toString(): String =
        "StreamingConfigExtension(maxPerFocusBuffer=$maxPerFocusBuffer, streamingBufferPolicy=$streamingBufferPolicy)"
}

/**
 * Dataset-oriented validation wiring (architecture §9.2).
 *
 * [auxiliaryGraphs] supplies IRIs not present on the given [com.geoknoesis.kastor.rdf.Dataset]
 * (offline closure). [shapesGraphNamedGraph] selects shapes from the dataset when non-null.
 */
public class DatasetValidationConfig(
    public val shapesGraphNamedGraph: Iri? = null,
    public val auxiliaryGraphs: Map<Iri, RdfGraph> = emptyMap(),
    public val discoverShapesGraphFromData: Boolean = true,
    /**
     * Optional dataset used to resolve [shapesGraphNamedGraph] and `sh:shapesGraph` targets
     * when calling [ShaclValidator.validate]; [ShaclValidator.validateDataset] passes its argument here implicitly.
     */
    public val validationDataset: Dataset? = null,
) {
    public fun copy(
        shapesGraphNamedGraph: Iri? = this.shapesGraphNamedGraph,
        auxiliaryGraphs: Map<Iri, RdfGraph> = this.auxiliaryGraphs,
        discoverShapesGraphFromData: Boolean = this.discoverShapesGraphFromData,
        validationDataset: Dataset? = this.validationDataset,
    ): DatasetValidationConfig = DatasetValidationConfig(
        shapesGraphNamedGraph = shapesGraphNamedGraph,
        auxiliaryGraphs = auxiliaryGraphs,
        discoverShapesGraphFromData = discoverShapesGraphFromData,
        validationDataset = validationDataset,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is DatasetValidationConfig &&
                shapesGraphNamedGraph == other.shapesGraphNamedGraph &&
                auxiliaryGraphs == other.auxiliaryGraphs &&
                discoverShapesGraphFromData == other.discoverShapesGraphFromData &&
                validationDataset == other.validationDataset
            )

    public override fun hashCode(): Int =
        java.util.Objects.hash(shapesGraphNamedGraph, auxiliaryGraphs, discoverShapesGraphFromData, validationDataset)

    public override fun toString(): String =
        "DatasetValidationConfig(shapesGraphNamedGraph=$shapesGraphNamedGraph, auxiliaryGraphs=$auxiliaryGraphs, " +
            "discoverShapesGraphFromData=$discoverShapesGraphFromData, validationDataset=$validationDataset)"

    /** Returns a mutable [Builder] initialized from this dataset validation configuration. */
    public fun toBuilder(): Builder = Builder(this)

    /** ABI-safe fluent builder for [DatasetValidationConfig]. */
    public class Builder public constructor(source: DatasetValidationConfig = DatasetValidationConfig()) {
        private var shapesGraphNamedGraph: Iri? = source.shapesGraphNamedGraph
        private val auxiliaryGraphs: MutableMap<Iri, RdfGraph> = LinkedHashMap(source.auxiliaryGraphs)
        private var discoverShapesGraphFromData: Boolean = source.discoverShapesGraphFromData
        private var validationDataset: Dataset? = source.validationDataset

        /** Sets the named graph IRI from which shapes are loaded. */
        public fun shapesGraphNamedGraph(value: Iri?): Builder = apply { shapesGraphNamedGraph = value }

        /** Registers an offline auxiliary graph for `owl:imports` / `sh:shapesGraph` resolution. */
        public fun auxiliaryGraph(iri: Iri, graph: RdfGraph): Builder = apply { auxiliaryGraphs[iri] = graph }

        /** Replaces all offline auxiliary graphs. */
        public fun auxiliaryGraphs(values: Map<Iri, RdfGraph>): Builder = apply {
            auxiliaryGraphs.clear()
            auxiliaryGraphs.putAll(values)
        }

        /** Sets whether `sh:shapesGraph` triples are discovered from the data graph. */
        public fun discoverShapesGraphFromData(value: Boolean): Builder = apply { discoverShapesGraphFromData = value }

        /** Sets the backing [Dataset] used to resolve named shapes graphs. */
        public fun validationDataset(value: Dataset?): Builder = apply { validationDataset = value }

        /** Builds an immutable [DatasetValidationConfig]. */
        public fun build(): DatasetValidationConfig = DatasetValidationConfig(
            shapesGraphNamedGraph = shapesGraphNamedGraph,
            auxiliaryGraphs = LinkedHashMap(auxiliaryGraphs),
            discoverShapesGraphFromData = discoverShapesGraphFromData,
            validationDataset = validationDataset,
        )
    }

    public companion object {
        /** Returns a fresh [Builder] with default dataset validation settings. */
        @JvmStatic
        public fun builder(): Builder = Builder()
    }
}
