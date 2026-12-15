# Kastor Holon (`rdf-holon`)

`com.geoknoesis.kastor:rdf-holon` implements **RDF Holons** — self-contained, verifiable, SHACL-validated RDF graph packages with typed metadata, structural profiles, and provenance.

## Features

- **Declarative Holon model:** Package data graphs alongside their SHACL shapes, provenance, and metadata in a single unit.
- **Bundled SHACL-for-SHACL validation:** Validates shapes graphs against the bundled W3C SHACL-for-SHACL graph (`shacl-shacl.ttl`) with detailed violation diagnostics on ill-formed shapes.
- **Injectable SHACL validator:** Defaults to Kastor's native SHACL 1.2 engine (`HolonValidators.default`) while allowing callers to inject custom `ShaclValidator` instances.
- **W3C notice compliance:** Ships `META-INF/W3C-SHACL-NOTICE` inside published JARs.

## Installation

```kotlin
dependencies {
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
    implementation("com.geoknoesis.kastor:rdf-core")
    implementation("com.geoknoesis.kastor:rdf-holon")
}
```

## Documentation

- [SHACL Validation Guide](../../docs/kastor/guides/how-to-validate-shacl.md)
- [Release Contract](../../docs/reference/release-contract.md)
