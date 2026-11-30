## Factory DSL

```kotlin
// Provider registry (explicit configuration)
val repo = RdfProviderRegistry.create(
  RdfConfig(providerId = "jena", variantId = "memory")
)

val persistentRepo = RdfProviderRegistry.create(
  RdfConfig(providerId = "jena", variantId = "tdb2", options = mapOf("location" to "/data/tdb2"))
)

// Repository builder DSL (convenience)
val repo2 = Rdf.repository {
  providerId = "jena"
  variantId = "memory"
}
```

### Configuration Model

```kotlin
// Repository configuration
val config = RdfConfig(
    providerId = "jena",
    variantId = "tdb2",
    options = mapOf("location" to "/data/tdb2")
)
```

### Variant Discovery

```kotlin
val providers = RdfProviderRegistry.discoverProviders()
providers.forEach { provider ->
    provider.variants().forEach { variant ->
        println("${provider.id}:${variant.id} — ${variant.description}")
        if (variant.defaultOptions.isNotEmpty()) {
            println("  defaults: ${variant.defaultOptions}")
        }
    }
}
```

### Discovery
`RdfProviderRegistry` finds providers via Java `ServiceLoader` on JVM. You can also register a provider programmatically.

For a controlled JVM deployment, register providers explicitly when automatic
discovery is undesirable. This does not establish Android or Kotlin/Native support:

```kotlin
// Register a provider explicitly on a supported JVM runtime.
RdfProviderRegistry.register(JenaProvider())
```

See [Android/KMP Guide](../guides/android-kmp.md) for platform-specific setup.




