# Kastor Guides

{% include version-banner.md %}

This section contains task‑oriented guides for accomplishing specific outcomes.
Each guide is scoped, reproducible, and includes prerequisites and expected outputs.

**Terminology:** RDF and Kastor terms (**repository**, **dataset**, **SHACL shape**, **provider**, …) are defined in the [**Glossary**](../concepts/glossary.md).

**Diátaxis:** these pages are **how-to guides** (task-first). Tutorials vs explanation vs reference — [**How documentation fits together**](../getting-started/documentation-guide.md) (includes anti-patterns).

## Available Guides

### **Best Practices**
- [Best Practices](best-practices.md) - Guidelines for effective Kastor usage
- [Error Handling](error-handling.md) - Comprehensive guide to error handling and error codes
- [Extending Kastor](extending.md) - How to extend Kastor with custom functionality
- [Android & KMP Support](android-kmp.md) - Platform-specific setup and ServiceLoader alternatives

### **How‑To Guides**
- [How to Create a Custom Vocabulary](how-to-create-vocabulary.md) - Define typed vocabulary constants
- [How to test RDF graphs](how-to-test-rdf-graphs.md) - Golden Turtle, isomorphism assertions, and the `kastor-rdf` CLI
- [How to Parse RDF](how-to-parse-rdf.md) - Load RDF data into graphs
- [How to Serialize RDF](how-to-serialize-rdf.md) - Export graphs to standard formats
- [Typed SPARQL bindings & Flow](how-to-sparql-bindings-and-flows.md) - `getAs` / `getAsOrThrow`, required columns, and `Flow` over results and parse streaming
- [JSON-LD Compaction and Framing](json-ld-compaction-framing.md) - Understanding JSON-LD transformations and data preservation
- [Debug Mode](debug-mode.md) - Enable prefix expansion and query tracing for troubleshooting
- [Performance Guide](performance.md) - Performance best practices and benchmarks
- [How to Validate with SHACL](how-to-validate-shacl.md) - Validate data with shapes
- [How to Create SHACL Shapes](how-to-create-shacl-shapes.md) - Author shapes with the SHACL DSL
- [How to Check Ontology Quality](how-to-ontology-quality.md) - OWL/SKOS quality catalogues, CLI, and semantic (embedding) tier
- [How to Perform Reasoning](how-to-reasoning.md) - Run RDFS inference
- [How to Use Datasets](how-to-use-datasets.md) - Query across named graphs
- [How to Work with Named Graphs](how-to-named-graphs.md) - Manage datasets
- [How to Use Transactions](how-to-transactions.md) - Atomic write operations
- [Migrating from 0.2.x to the 0.3 Line](migrating-to-0.3.md) - Package moves, removed fields, non-`data` value classes, priority ordering, exceptions, BOM changes
- [Migrating from 0.1.x to 0.2 (RDF 1.2)](migrating-to-rdf-1.2.md) - Triple terms, LangString, AST, persistence notes

### **Tutorials and Examples**
- [Guides hub](guides.md) - Index of core workflow how-tos
- [Cookbook](cookbook.md) - Practical examples and recipes
- [Kastor Query DSL Tutorial](kastor-query-dsl-tutorial.md) - Deep dive into the query DSL

### **Support and Troubleshooting**
- [FAQ](faq.md) - Frequently asked questions
- [Troubleshooting](troubleshooting.md) - Common issues and solutions

## Guide Categories

### **For Beginners**
- Start with [Getting Started](../getting-started/README.md)
- Follow [Best Practices](best-practices.md)
- Check [FAQ](faq.md) for common questions

### **For Intermediate Users**
- Explore [Cookbook](cookbook.md) for practical examples
- Learn [Query DSL](kastor-query-dsl-tutorial.md)
- Understand [Extending Kastor](extending.md)

### **For Advanced Users**
- Master [Best Practices](best-practices.md)
- Customize with [Extending Kastor](extending.md)
- Troubleshoot with [Troubleshooting](troubleshooting.md)

## Related Resources

- [Core API](../api/core-api.md) - Complete API reference
- [Concepts](../concepts/README.md) - Understanding RDF fundamentals
- [Features](../features/README.md) - Advanced capabilities
- [Providers](../providers/README.md) - Backend implementations



