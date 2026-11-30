# Manual and generated domain modeling

Both approaches can produce valid Kotlin domain interfaces. The difference is
where declarations are maintained and which checks are automated; generation does
not make runtime RDF data correct by construction.

## Maintenance responsibilities

| Task | Manual interfaces | Kastor Gen |
|---|---|---|
| Define property names and types | Maintain Kotlin declarations and RDF annotations. | Derive supported declarations from configured SHACL/context inputs. |
| Change an ontology | Review and update declarations by hand. | Regenerate, review the API diff and compile dependent code. |
| Validate incoming RDF | Configure graph validation and handle failures. | Configure graph validation and handle failures. |
| Handle unsupported constraints | Implement or validate explicitly. | Follow processor diagnostics and the supported profile; do not assume the constraint became a Kotlin type. |
| Migrate data or application behavior | Application work. | Application work. |

## Cardinality example

This is an illustrative domain fragment, assuming the shape declares a required
single title and an optional single description:

```kotlin
interface Catalog {
    val title: String
    val description: String?
}
```

A manual author can write this interface too. Generation avoids repeating those
supported shape declarations across interfaces, wrappers and records. Missing RDF
titles can still cause materialization/access failures. A non-null Kotlin return
type is not proof that every stored resource satisfies the shape.

## Ontology changes

If a shape changes description from optional to required, regeneration can change
`String?` to `String`. Compile application code against the result, validate
existing RDF and plan data migration. Regeneration alone does not repair old data
or prove compatibility with previous consumers.

## Integration tradeoffs

Manual interfaces can be useful for a small, deliberately stable domain surface.
Generation is useful when many declarations come from governed ontology files.
It adds build inputs, processor/runtime version alignment and generated-source
review. Multiple ontology inputs still require naming and semantic conflict
resolution; no linear or exponential complexity claim is established here.

This repository has no controlled benchmark for developer time, error reduction
or financial savings. Compare equivalent workflows on your project rather than
using illustrative estimates as measured results.

## Related

- [Benefits and limits](benefits.md)
- [Getting started](../tutorials/getting-started.md)
- [Processor reference](../reference/processor.md)
- [Runtime and materialization](../reference/runtime.md)
