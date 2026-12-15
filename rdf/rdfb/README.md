# Kastor RDF-B (`rdf-rdfb`)

`com.geoknoesis.kastor:rdf-rdfb` implements **RDF-B**, Kastor's compact binary RDF 1.2 serialization and indexed query format.

> **Standards note:** RDF-B is a Kastor-defined binary format (`https://kastor.geoknoesis.com/ns/rdfb/preset/core-v1`), not a W3C Recommendation. It faithfully round-trips W3C RDF 1.2 terms including directional language strings and nested triple terms.

## Features

- **Compact binary encoding (`RdfbCompactEncoder` / `RdfbCompactDecoder`):** Dictionary-coded IRIs, blank nodes, typed/directional literals, and RDF 1.2 triple terms with optional preset vocabulary compression.
- **Indexed binary store (`RdfbIndex`):** Memory-mapped / in-memory SPO/POS/OSP triple index supporting sub-millisecond lookups, prefix scans, and `AutoCloseable` resource semantics.
- **Hardened bounds (`RdfbLimits`):** Configurable uncompressed payload caps (checked before file reads), checked 64-bit section offsets, and bounded triple-term nesting depth (`<= 64`).
- **Unified error hierarchy:** `RdfbException` extends `RdfExtensionException` (`RdfException`).

## Installation

```kotlin
dependencies {
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
    implementation("com.geoknoesis.kastor:rdf-core")
    implementation("com.geoknoesis.kastor:rdf-rdfb")
}
```

## Quick Start

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.rdfb.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

val graph = Rdf.graph {
    val alice = iri("https://example.org/alice")
    alice has FOAF.name with "Alice"
}

val bytes: ByteArray = RdfbCompact.encode(graph)
val decoded: MutableRdfGraph = RdfbCompact.decode(bytes)
```

## Documentation

- [Core RDF API](../../docs/kastor/api/core-api.md)
- [Release Contract](../../docs/reference/release-contract.md)
