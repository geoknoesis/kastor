# Benefits and tradeoffs

{% include version-banner.md %}

Kastor provides a Kotlin-facing RDF term model, graph DSL and provider seam. It
can reduce repeated adapter code when an application uses several RDF backends;
provider capabilities and operational behavior still need application tests.

## What the abstraction provides

| Capability | Benefit | Boundary |
|---|---|---|
| Typed RDF terms and triple constructors | Make subject/predicate/object roles explicit in Kotlin. | Runtime strings and stored RDF still need validation. |
| Graph DSL | Express graph writes using shared vocabulary objects. | Does not infer authorization, transactions or ontology entailment. |
| Provider registry | Select a supported backend through one configuration model. | Persistence, isolation, query features and limits remain provider-specific. |
| SPARQL builders | Construct supported queries without concatenating structural fragments. | Raw query strings and data-dependent errors are evaluated by the provider. |
| Kastor Gen | Derive domain declarations from supported ontology inputs. | Regenerate, review API changes and validate external RDF. |

## Evaluate adoption

Start with a bounded workflow: load a fixture, perform a query, validate the
expected result and close the repository. Repeat against the providers you plan
to support. Test named-graph scope, literal identity, rollback, timeout behavior
and resource cleanup before treating providers as interchangeable.

No controlled study in this repository establishes a percentage reduction in
code, defects, provider-switching time, onboarding time or cost. Earlier numeric
productivity estimates were illustrative and are not performance evidence.

## Costs to account for

- A shared API cannot expose every provider extension portably.
- Runtime RDF is not made valid by a Kotlin type declaration alone.
- Domain mapping adds processor/runtime alignment and generated-source review.
- Provider memory, query plans, persistence and server limits need deployment
  configuration. A bounded returned result does not bound every backend operation.
- Kastor is currently a source/snapshot workflow; see [installation](installation.md).

## Next steps

- [Complete quickstart](quick-start.md)
- [Code comparison](comparisons.md)
- [Provider comparison](../providers/provider-comparison.md)
- [Kastor Gen benefits and limits](../../kastor-gen/getting-started/benefits.md)
