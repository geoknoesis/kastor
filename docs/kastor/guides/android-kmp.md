# JVM, Android and Kotlin Multiplatform boundaries

{% include version-banner.md %}

Kastor currently builds JVM artifacts with a JDK 21 toolchain. It does not publish
Kotlin/Native, JavaScript or common-source-set variants, and this repository has
no Android compatibility test lane. An Android API-level minimum has not been
established. Do not treat provider registration as platform compatibility.

## Supported deployment

Use the JVM artifacts in JVM applications with the dependencies described in
[installation](../getting-started/installation.md). A Kotlin Multiplatform
application can isolate Kastor in its JVM target or call a JVM service through an
application-owned protocol. Kastor classes cannot be imported into `commonMain`
or `iosMain` merely by writing an `expect`/`actual` wrapper.

Android use requires a separate evaluation of JVM bytecode/API support, the chosen
provider, transitive dependencies and packaging. These are not validated release
capabilities. There is no supported iOS memory-provider implementation in this
artifact; the bundled memory provider uses JVM classes too.

## Explicit provider registration on JVM

On a JVM deployment where automatic discovery is undesirable, supply a registry
with discovery disabled. This complete fragment requires `rdf-core` and `rdf-jena`:

```kotlin
import com.geoknoesis.kastor.rdf.DefaultProviderRegistry
import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.jena.JenaProvider

val registry = DefaultProviderRegistry(
    autoDiscover = false,
    registerDefaultMemoryProvider = false,
).also { it.register(JenaProvider()) }

Rdf.repository(registry) {
    providerId = "jena"
    variantId = "memory"
}.use { repository ->
    check(repository.listGraphs().isEmpty())
}
```

Explicit registration controls discovery and provider selection. It does not add
missing APIs, compile dependencies for a different platform, or bypass provider
capability checks. Register reasoning/validation adapters separately when those
features are required; see [extending Kastor](extending.md).

## Related

- [Compatibility matrix](../reference/compatibility.md)
- [Provider architecture](../features/enhanced-providers.md)
- [Factory DSL](../reference/factory.md)
