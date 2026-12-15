# DSL Reference

## TripleDsl and GraphDsl API Reference

### Prefix Mapping Configuration

#### `prefixes(configure: MutableMap<String, String>.() -> Unit)`
Configure multiple prefix mappings at once using `MutableMap` operations (`put` or indexed assignment).

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.DCAT
import com.geoknoesis.kastor.rdf.vocab.DCTERMS
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    prefixes {
        put("foaf", FOAF.namespace)
        put("dcat", DCAT.namespace)
        put("dcterms", DCTERMS.namespace)
    }

    val person = iri("http://example.org/person")
    person - qname("foaf:name") - "Alice"
}
```

#### `prefix(name: String, namespace: String)`
Add a single prefix mapping.

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    prefix("foaf", FOAF.namespace)

    val person = iri("http://example.org/person")
    person - qname("foaf:name") - "Alice"
}
```

#### `qname(iriOrQName: String): Iri`
Create an IRI from a QName or full IRI string. Built-in prefixes (`rdf`, `rdfs`, `owl`, `sh`, `xsd`, `skos`, `prov`, `dcat`, `dcterms`, `void`, `geo`, `time`, `h`, `obo`) are pre-registered in every DSL block.

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    prefix("foaf", FOAF.namespace)

    val nameIri = qname("foaf:name") // Returns Iri("http://xmlns.com/foaf/0.1/name")
    val person = iri("http://example.org/person")
    person - nameIri - "Alice"
}
```

### Triple Creation Syntax

#### Ultra-Compact Syntax (Bracket Notation)

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    val person = iri("http://example.org/person")

    // With vocabulary constants
    person[FOAF.name] = "Alice"
    person[FOAF.age] = 30

    // With QNames (requires prefix mapping for non-built-in prefixes)
    prefix("foaf", FOAF.namespace)
    person[qname("foaf:name")] = "Alice"
    person[qname("foaf:age")] = 30
}
```

**Supported value types:**
- `String` -> `Literal(value, XSD.string)`
- `Int` / `Long` -> `TypedLiteral` (`xsd:integer` / `xsd:long`)
- `Double` / `Float` -> `TypedLiteral` (`xsd:double` / `xsd:float`)
- `Boolean` -> `TypedLiteral` (`xsd:boolean`)
- `RdfTerm` / `RdfResource` -> used as-is

#### Natural Language Syntax

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    val person = iri("http://example.org/person")

    // With vocabulary constants
    person `is` FOAF.Person
    person has FOAF.name with "Alice"

    // With QNames
    prefix("foaf", FOAF.namespace)
    person has qname("foaf:name") with "Alice"
    person has qname("foaf:age") with 30
}
```

#### Minus Operator Syntax

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    val person = iri("http://example.org/person")

    // With vocabulary constants
    person - FOAF.name - "Alice"

    // With QNames
    prefix("foaf", FOAF.namespace)
    person - qname("foaf:name") - "Alice"
    person - qname("foaf:age") - 30
}
```

### QName Resolution

#### Explicit Resolution with `qname(...)`
Pass prefixed names to `qname(...)` to resolve them against the DSL block's prefix mappings:

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.DCAT
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    prefixes {
        put("foaf", FOAF.namespace)
        put("dcat", DCAT.namespace)
    }

    val person = iri("http://example.org/person")
    person - qname("foaf:name") - "Alice"      // -> http://xmlns.com/foaf/0.1/name
    person - qname("dcat:keyword") - "example" // -> http://www.w3.org/ns/dcat#keyword
}
```

#### QName Detection Rules
`qname(value)` treats `value` as a QName when:
- It contains a colon (`:`) and neither starts nor ends with a colon.
- Its prefix is explicitly declared via `prefix(...)`/`prefixes { ... }` (user-declared prefixes always win), OR it does not start with an absolute URI scheme (`http://`, `https://`, `urn:`, `mailto:`, `tel:`, `file:`, `data:`).

#### Error Handling
```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF

repo.add {
    prefix("foaf", FOAF.namespace)
    val person = iri("http://example.org/person")

    // Throws IllegalArgumentException: Unknown prefix: 'unknown'
    person - qname("unknown:name") - "Alice"
}
```

### Standalone Graph Creation

#### `Rdf.graph { }`
Create a standalone mutable RDF graph with the same DSL syntax:

```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.DCAT
import com.geoknoesis.kastor.rdf.vocab.FOAF

val graph = Rdf.graph {
    prefixes {
        put("foaf", FOAF.namespace)
        put("dcat", DCAT.namespace)
    }

    val person = iri("http://example.org/person")
    person - qname("foaf:name") - "Alice"
    person[qname("foaf:age")] = 30
    person has qname("dcat:keyword") with "example"
}

println("Graph has ${graph.getTriples().size} triples")
```

### Best Practices

1. **Prefer typed vocabulary constants (`FOAF.name`, `RDF.type`, `DCTERMS.title`)** when working with standard vocabularies for compile-time checking and IDE autocomplete.
2. **Scope prefix declarations per DSL block:** each `repo.add { }` or `Rdf.graph { }` block has its own prefix table seeded with the built-in prefixes (`rdf`, `rdfs`, `owl`, `sh`, `xsd`, `skos`, `prov`, `dcat`, `dcterms`, `void`, `geo`, `time`).
3. **Mix vocabulary constants, `qname(...)`, and `iri(...)` freely:**
```kotlin
import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.vocab.FOAF
import com.geoknoesis.kastor.rdf.vocab.RDF

repo.add {
    prefix("foaf", FOAF.namespace)
    val person = iri("http://example.org/person")
    person - RDF.type - FOAF.Person
    person - FOAF.name - "Alice"
    person - qname("foaf:mbox") - iri("mailto:alice@example.org")
    person - iri("http://example.org/customProperty") - "value"
}
```
