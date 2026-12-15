// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

import java.io.File
import java.io.FileNotFoundException

internal object RdfFactorySupport {
    fun memory(): RdfRepository {
        val preferredId = DefaultRdfProvider.get().takeIf { it != DefaultRdfProvider.DEFAULT_PROVIDER_ID }
        val discovered = RdfProviderRegistry.discoverProviders()
        val ordered = if (preferredId != null) {
            discovered.filter { it.id == preferredId } + discovered.filterNot { it.id == preferredId }
        } else {
            discovered
        }
        val provider = ordered.firstOrNull {
            it !is com.geoknoesis.kastor.rdf.provider.MemoryRepositoryProvider && it.supportsVariant("memory") &&
                runCatching { it.getCapabilities("memory").declaresSparqlSupport() }.getOrDefault(false)
        } ?: throw RdfProviderException(
            "Rdf.memory() requires a SPARQL-capable provider on the classpath. " +
                "Add either 'com.geoknoesis.kastor:rdf-jena' or 'com.geoknoesis.kastor:rdf-rdf4j' " +
                "to your dependencies, or call Rdf.repository { providerId = \"memory\" } " +
                "to use the limited graph-only memory provider explicitly.",
            RdfErrorCode.PROVIDER_NOT_FOUND
        )
        return Rdf.repository {
            providerId = provider.id
            variantId = "memory"
        }
    }

    fun memoryWithInference(): RdfRepository {
        val (selectedProvider, selectedVariant) = RdfProviderDiscovery.findMemoryInference()
            ?: throw RdfProviderException(
                "Rdf.memoryWithInference() requires a provider that supports RDFS inference. " +
                    "Add either 'com.geoknoesis.kastor:rdf-jena' or 'com.geoknoesis.kastor:rdf-rdf4j' " +
                    "(or register an inference-capable provider) to your dependencies.",
                RdfErrorCode.PROVIDER_NOT_FOUND
            )
        return Rdf.repository {
            providerId = selectedProvider
            variantId = selectedVariant
            inference = true
        }
    }

    fun persistent(location: String): RdfRepository {
        val (selectedProvider, selectedVariant) = RdfProviderDiscovery.findPersistent()
            ?: throw RdfProviderException(
                "Rdf.persistent() requires a provider with a persistent backend. " +
                    "Add either 'com.geoknoesis.kastor:rdf-jena' or 'com.geoknoesis.kastor:rdf-rdf4j' " +
                    "(or register a persistent-capable provider) to your dependencies.",
                RdfErrorCode.PROVIDER_NOT_FOUND
            )
        return Rdf.repository {
            providerId = selectedProvider
            variantId = selectedVariant
            this.location = location
        }
    }

    fun parseFromFile(filePath: String, format: String): MutableRdfGraph {
        val file = existingFile(filePath)
        val baseIri = file.absoluteFile.toURI().toString()
        return file.inputStream().use { stream -> RdfParsing.graph(stream, format, baseIri) }
    }

    fun parseDatasetFromFile(filePath: String, format: String): Dataset {
        RdfParsing.quadFormat(format, "parseFromFile()")
        val file = existingFile(filePath)
        val baseIri = file.absoluteFile.toURI().toString()
        return RdfParsing.newDataset { repository ->
            file.inputStream().use { stream -> RdfParsing.dataset(repository, stream, format, baseIri) }
        }
    }

    fun buildRepository(builder: Rdf.RdfRepositoryBuilder): RdfRepository {
        val options = buildMap<String, String> {
            putAll(builder.snapshotOptions())
            // Only thread `location` through when the caller explicitly set it.
            // This avoids handing a phantom `data` directory to memory variants
            // that do not need any storage path.
            builder.location?.let { put("location", it) }
            putIfAbsent("inference", builder.inference.toString())
            if (builder.inference) put("inference", "true")
        }
        val config = RdfConfig(
            providerId = builder.providerId,
            variantId = builder.variantId,
            options = options,
            requirements = builder.requirements.takeIf { it != ProviderRequirements() }
        )
        return builder.registry.create(config)
    }

    private fun existingFile(filePath: String): File {
        val file = File(filePath)
        if (!file.exists()) throw FileNotFoundException("RDF file not found: $filePath")
        return file
    }
}
