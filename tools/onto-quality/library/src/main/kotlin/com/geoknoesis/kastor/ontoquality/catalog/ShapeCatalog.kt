// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.catalog

import com.geoknoesis.kastor.ontoquality.QualityCategory
import com.geoknoesis.kastor.ontoquality.PitfallReference
import com.geoknoesis.kastor.ontoquality.QualityTier
import com.geoknoesis.kastor.rdf.RdfGraph

public interface ShapeCatalog {
    public val id: String
    public val name: String
    public val version: String

    /**
     * Maps shape resource IRIs (and optionally extension-specific keys such as engine **violationCode** strings)
     * to reporting metadata. Lookup tries the violation's shape IRI first, then **violationCode** when the URI is absent.
     */
    public val shapeMetadata: Map<String, ShapeMetadata>
    public fun loadShapesGraph(): RdfGraph
}

public data class ShapeMetadata(
    public val category: QualityCategory,
    public val pitfall: PitfallReference?,
    public val tier: QualityTier,
)
