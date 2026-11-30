// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * Basic Formal Ontology (BFO 2.0) class and core relation IRIs under the OBO PURL scheme.
 *
 * Kotlin names follow the BFO specification labels (e.g. [materialEntity]); IRIs use official
 * `BFO_…` local names. Use with the triple / graph DSL: `instance is BFO.materialEntity`,
 * `part has BFO.partOf with whole`, etc.
 *
 * @see <a href="https://github.com/BFO-ontology/BFO">BFO repository</a>
 * @see <a href="http://purl.obolibrary.org/obo/bfo.owl">bfo.owl</a>
 */
public object BFO {
    // --- Root ---
    public val entity: Iri by lazy { OBO.term("BFO_0000001") }

    // --- Continuant branch ---
    public val continuant: Iri by lazy { OBO.term("BFO_0000002") }
    public val independentContinuant: Iri by lazy { OBO.term("BFO_0000004") }
    public val spatialRegion: Iri by lazy { OBO.term("BFO_0000006") }
    public val specificallyDependentContinuant: Iri by lazy { OBO.term("BFO_0000020") }
    public val genericallyDependentContinuant: Iri by lazy { OBO.term("BFO_0000031") }
    public val immaterialEntity: Iri by lazy { OBO.term("BFO_0000141") }
    public val continuantFiatBoundary: Iri by lazy { OBO.term("BFO_0000140") }
    public val oneDimensionalContinuantFiatBoundary: Iri by lazy { OBO.term("BFO_0000142") }
    public val twoDimensionalContinuantFiatBoundary: Iri by lazy { OBO.term("BFO_0000146") }
    public val zeroDimensionalContinuantFiatBoundary: Iri by lazy { OBO.term("BFO_0000147") }

    public val quality: Iri by lazy { OBO.term("BFO_0000019") }
    public val relationalQuality: Iri by lazy { OBO.term("BFO_0000145") }
    public val realizableEntity: Iri by lazy { OBO.term("BFO_0000017") }
    public val disposition: Iri by lazy { OBO.term("BFO_0000016") }
    public val function: Iri by lazy { OBO.term("BFO_0000034") }
    public val role: Iri by lazy { OBO.term("BFO_0000023") }

    public val materialEntity: Iri by lazy { OBO.term("BFO_0000040") }
    public val fiatObjectPart: Iri by lazy { OBO.term("BFO_0000024") }
    public val objectAggregate: Iri by lazy { OBO.term("BFO_0000027") }
    /** BFO "object": maximal causally unified material entity (`BFO_0000030`). */
    public val bfoObject: Iri by lazy { OBO.term("BFO_0000030") }
    public val site: Iri by lazy { OBO.term("BFO_0000029") }

    public val zeroDimensionalSpatialRegion: Iri by lazy { OBO.term("BFO_0000018") }
    public val oneDimensionalSpatialRegion: Iri by lazy { OBO.term("BFO_0000026") }
    public val twoDimensionalSpatialRegion: Iri by lazy { OBO.term("BFO_0000009") }
    public val threeDimensionalSpatialRegion: Iri by lazy { OBO.term("BFO_0000028") }

    // --- Occurrent branch ---
    public val occurrent: Iri by lazy { OBO.term("BFO_0000003") }
    public val temporalRegion: Iri by lazy { OBO.term("BFO_0000008") }
    public val spatiotemporalRegion: Iri by lazy { OBO.term("BFO_0000011") }
    public val process: Iri by lazy { OBO.term("BFO_0000015") }
    public val processBoundary: Iri by lazy { OBO.term("BFO_0000035") }
    public val processProfile: Iri by lazy { OBO.term("BFO_0000144") }
    public val history: Iri by lazy { OBO.term("BFO_0000182") }
    public val oneDimensionalTemporalRegion: Iri by lazy { OBO.term("BFO_0000038") }
    public val zeroDimensionalTemporalRegion: Iri by lazy { OBO.term("BFO_0000148") }

    // --- Core relations (declared in RO / OBO; same PURL namespace) ---
    /** Continuant or occurrent parthood (`BFO_0000050`). */
    public val partOf: Iri by lazy { OBO.term("BFO_0000050") }

    /** Inverse of [partOf] (`BFO_0000051`). */
    public val hasPart: Iri by lazy { OBO.term("BFO_0000051") }
}
