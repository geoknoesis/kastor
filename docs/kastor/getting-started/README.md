# Getting Started with Kastor

{% include version-banner.md %}

This section contains everything you need to get up and running with the Kastor RDF framework.
By the end of these pages, you will have a working repository, a small graph, and your first query result.

Not sure whether you need a tutorial, a how-to, or API reference? Read [**How documentation fits together**](documentation-guide.md) first. Undefined terms (**repository**, **provider**, **dataset**, **shape**, …) are collected in the [**Glossary**](../concepts/glossary.md).

## Why Kastor (quick orientation)
Kastor is **domain-first RDF**: build pure Kotlin domain interfaces and keep RDF access in a side-channel, while the core DSL stays vocabulary-agnostic and explicit. If that is your goal, start here; for the full rationale, see [Design Philosophy](../philosophy.md).

## 📋 Quick Navigation

### **First Steps**
- [How documentation fits together](documentation-guide.md) — Diátaxis map (tutorial / how-to / explanation / reference)
- [**Kastor in 5 minutes**](kastor-in-5-minutes.md) — one-page sampler (DSL, SPARQL, providers, SHACL, Gen, quality)
- [Comparison with other RDF APIs](comparison-with-other-apis.md) — Jena, RDF4J, rdflib, and when to choose what
- [Getting Started](getting-started.md) - Complete setup and introduction guide
- [Quick Start](quick-start.md) - Copy-paste Kotlin examples to get started immediately
- [**Java 21 Quick Start**](java-quickstart.md) - Pure Java 21 usage with `RdfJava`, Turtle/JSON-LD, sandboxed SPARQL, and SHACL validation
- [**Spring Boot 3 Quick Start**](spring-boot-quickstart.md) - Spring Boot 3 (Java 21 & Kotlin) `@Configuration`, lifecycle cleanup, content negotiation, and transactions
- [Installation](installation.md) - Detailed installation instructions

### **Configuration**
- [Configuration Variants](configuration-variants.md) - Different ways to configure Kastor

## 🚀 Recommended Learning Path

Start with **Kastor in 5 minutes** for a fast overview or **Quick Start** for a full copy-paste project:

1. **Primary entry point (fast tour)**: [**Kastor in 5 minutes**](kastor-in-5-minutes.md) — capabilities on one page with a single combined example
2. **Primary entry point (hands-on)**: [**Quick Start**](quick-start.md) — complete copy-paste Kotlin examples
3. **Install**: [Installation](installation.md) — dependency coordinates, BOM, and local builds
4. **Configure**: [Configuration Variants](configuration-variants.md) — customize providers and storage
5. **Background**: [Getting Started](getting-started.md) — additional Jena-wrapping intro and rationale

## 📚 Next Steps

After completing the getting started materials:

- **Learn Concepts**: Explore [RDF Fundamentals](../concepts/rdf-fundamentals.md)
- **Try Tutorials**: Follow [Hello World Tutorial](../tutorials/hello-world.md)
- **Explore API**: Check out the [Core API](../api/core-api.md)
- **Choose Provider**: Compare [Available Providers](../providers/README.md)

## 🔗 Related Resources

- [Best Practices](../guides/best-practices.md) - Guidelines for effective usage
- [FAQ](../guides/faq.md) - Frequently asked questions
- [Troubleshooting](../guides/troubleshooting.md) - Common issues and solutions



