---
title: Implementation status
description: High-level snapshot of major Kastor components and how they are validated (CI, tests, conformance).
---

# Implementation status

{% include version-banner.md %}

This is a **high-level** snapshot for the docs site, not an exhaustive module list. For Gradle graph details, see [Repository architecture](../concepts/architecture.md). Release truth is [**CHANGELOG**](https://github.com/geoknoesis/kastor/blob/main/CHANGELOG.md) and published artifacts (see [Installation](../getting-started/installation.md)).

The current development version is not on Maven Central; follow the source/composite workflow in [Installation](../getting-started/installation.md). Statuses use the following meanings:

- **Implemented** — In published artifacts and intended for production use.
- **Implemented (optional)** — Separate coordinates or classpath; opt-in modules.
- **CI exercised** — Regular automated runs (full or smoke), as noted.

## RDF API & language surface

| Area | Status | Notes |
|------|--------|-------|
| **RDF 1.2 core model** (`rdf-core`, contracts) | Implemented | Kotlin API aligned with RDF 1.2 concepts; SPI-oriented design. |
| **String / marker SPARQL** (`rdf-core`) | Implemented | Query/update markers (`SparqlSelectQuery`, `UpdateQuery`) live directly in `rdf-core` without pulling the full Kotlin SPARQL DSL (`rdf-sparql-contract` holds internal-only shared sandbox/lexer helpers). |
| **Kotlin SPARQL DSL** (`sparql-lang`) | Implemented | AST, renderer, `select {}`, flows; **separate** Gradle module from `rdf:core` (0.2+). |
| **Graph / compact DSL** | Implemented | Core vocabulary-agnostic triple DSL. |
| **SHACL shapes DSL** (`rdf-shacl-dsl`) | Implemented | Depends on `sparql-lang` for embedded SPARQL constraints. |

## Stores & access

| Area | Status | Notes |
|------|--------|-------|
| **Memory / test graphs** | Implemented | In-process use cases. |
| **Apache Jena adapter** | Implemented | Repository wiring, TDB2 path, etc. |
| **Eclipse RDF4J adapter** | Implemented | Native store / repository variants. |
| **Remote SPARQL** (`rdf-sparql`) | Implemented | HTTP endpoints; no Jena/RDF4J required at compile time for the module itself. |
| **Reasoning facade** (`rdf:reasoning`) | Implemented (optional) | Materialization / OWL DL checks in advanced flows. |
| **Jena / RDF4J reasoner providers** | Implemented (optional) | **Not** transitive through store adapters; add `rdf-jena-reasoning` / `rdf-rdf4j-reasoning` or BOM. |

## Validation & quality

| Area | Status | Notes |
|------|--------|-------|
| **SHACL 1.2 validation** (`shacl-validation`) | Implemented | Native engine path; see [feature overview](../features/shacl-validation.md). |
| **Ontology quality** (`onto-quality` tools) | Implemented (tiers) | SHACL catalogues, metrics, optional LLM/embedding tiers; see [ontology quality](../features/ontology-quality.md). |

## Codegen

| Area | Status | Notes |
|------|--------|-------|
| **Kastor Gen** (Gradle plugin, KSP, runtime) | Implemented | [Kastor Gen](../../kastor-gen/) docs; ontology-driven Kotlin. |

## Conformance & automation

| Area | Status | Notes |
|------|--------|--------|
| **RDF 1.2 syntax harness** | Implemented; **CI**: smoke + optional full | Full corpus fetched in workflow (`scripts/fetch-conformance-data.py`); local smoke without it in default CI path. See [RDF 1.2 conformance](../concepts/rdf-1.2-conformance.md) and [**CONTRIBUTING**](https://github.com/geoknoesis/kastor/blob/main/CONTRIBUTING.md). |
| **SHACL W3C tests** | CI (tiered) | Module tests + extended workflow where configured. |

## Related

- [Roadmap & plans](roadmap.md)
- [Code quality](code-quality.md)
