// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.catalog

import com.geoknoesis.kastor.ontoquality.QualityChecker

public object BundledCatalogs {
    public val OWL_QUALITY: ShapeCatalog =
        ResourceCatalog(
            id = "owl-quality",
            name = "OWL Ontology Quality",
            version = "0.1.0",
            resourcePath = "/shapes/owl-quality-shacl.ttl",
        )
    public val SKOS_VALIDATION: ShapeCatalog =
        ResourceCatalog(
            id = "skos-validation",
            name = "SKOS Taxonomy Validation",
            version = "0.1.0",
            resourcePath = "/shapes/skos-validation-shacl.ttl",
        )
    public val DATA_QUALITY: ShapeCatalog =
        ResourceCatalog(
            id = "data-quality",
            name = "Data Quality Constraints",
            version = "0.1.0",
            resourcePath = "/shapes/dq-constraints-shacl.ttl",
        )

    public val EMBEDDING_QUALITY: ShapeCatalog =
        ResourceCatalog(
            id = "embedding-quality",
            name = "Embedding-based Ontology Quality",
            version = "0.2.0",
            resourcePath = "/shapes/embedding-quality-shacl.ttl",
        )

    public val MODERN_ENGINEERING: ShapeCatalog =
        ResourceCatalog(
            id = "modern-engineering",
            name = "Modern Ontology Engineering",
            version = "0.1.0",
            resourcePath = "/shapes/modern-engineering-shacl.ttl",
        )

    public val RDF12_QUALITY: ShapeCatalog =
        ResourceCatalog(
            id = "rdf12-quality",
            name = "RDF 1.2 Conformance",
            version = "0.1.0",
            resourcePath = "/shapes/rdf12-quality-shacl.ttl",
        )

    /**
     * **Documentation only:** methodological pitfalls when using SHACL for QC,
     * expressed as **`sh:NodeShape`** resources in the same tagging style as [OWL_QUALITY]
     * (`oqsh:pitfall` / `oqsh:category`) and [SKOS_VALIDATION] (`skvsh:rule` / `skvsh:category`).
     *
     * Every shape has **`sh:deactivated true`** so it never validates domain data.
     * Not included in [all] or [SKOS_VOCABULARY_QC]; load explicitly for registries or tooling.
     */
    public val SHACL_QC_DESIGN: ShapeCatalog =
        ResourceCatalog(
            id = "shacl-qc-design",
            name = "SHACL QC methodology (documentation shapes)",
            version = "0.1.0",
            resourcePath = "/shapes/shacl-qc-design-shacl.ttl",
        )

    /**
     * **Documentation / registry:** one deactivated `sh:NodeShape` per OOPS! catalogue entry P01–P41
     * plus Kastor extension pitfalls **K01–K07** (`skos:definition`, `oqsh:pitfall`). Shapes are `sh:deactivated true`;
     * they produce **no** validation results — use for portals, LLM context, or merged shape metadata.
     * Pair with [all] for active checks plus full pitfall discovery.
     */
    public val OOPS_PITFALL_REGISTRY: ShapeCatalog =
        ResourceCatalog(
            id = "oops-pitfall-registry",
            name = "OOPS! pitfall registry (P01–P41 + Kastor K01–K07)",
            version = "0.1.0",
            resourcePath = "/shapes/oops-pitfall-registry-shacl.ttl",
        )

    public val all: List<ShapeCatalog> =
        listOf(
            OWL_QUALITY,
            SKOS_VALIDATION,
            DATA_QUALITY,
            EMBEDDING_QUALITY,
            MODERN_ENGINEERING,
            RDF12_QUALITY,
        )

    /** Active validation bundles plus machine-readable OOPS! definitions (no extra violations). Same composition as [QualityChecker]'s [QualityChecker.Builder.withAllBundledCatalogs]. */
    public val allWithOopsRegistry: List<ShapeCatalog> = all + OOPS_PITFALL_REGISTRY

    /**
     * Recommended stack for **published SKOS vocabularies** and lightweight RDF datasets:
     * SKOS integrity and conventions, data-quality shapes, modern engineering / FAIR-style rules,
     * and RDF 1.2 hygiene — **without** [OWL_QUALITY] (often noisy for pure SKOS).
     *
     * For semantic-similarity shapes, use [SKOS_VOCABULARY_QC_WITH_EMBEDDING] after
     * `SemanticEnricher` from the `onto-quality-embed` module.
     */
    public val SKOS_VOCABULARY_QC: List<ShapeCatalog> =
        listOf(
            SKOS_VALIDATION,
            DATA_QUALITY,
            MODERN_ENGINEERING,
            RDF12_QUALITY,
        )

    public val SKOS_VOCABULARY_QC_WITH_EMBEDDING: List<ShapeCatalog> =
        SKOS_VOCABULARY_QC + EMBEDDING_QUALITY
}
