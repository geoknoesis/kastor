# API Documentation

{% include version-banner.md %}

This section provides comprehensive documentation for the Kastor RDF API, including core interfaces, DSL guides, and advanced API features.

> **Hosted KDoc API Reference:** Browse the generated multi-module Dokka KDoc reference at **[https://geoknoesis.github.io/kastor/api/](https://geoknoesis.github.io/kastor/api/)**.

## 📋 Core Documentation

### **Essential API Guides**
- [Hosted KDoc API Reference (Dokka)](https://geoknoesis.github.io/kastor/api/) - Generated multi-module Kotlin/Java API reference
- [Core API](core-api.md) - Fundamental interfaces and data model
- [API Reference](api-reference.md) - Complete API reference documentation
- [API Design Principles](api-design-principles.md) - Design philosophy and patterns

### **DSL Guides**
- [Compact DSL Guide](compact-dsl-guide.md) - Concise DSL syntax and patterns
- [RDFS DSL Guide](rdfs-dsl-guide.md) - Working with RDFS vocabularies
- [SKOS DSL Guide](skos-dsl-guide.md) - SKOS concept schemes, hierarchy, labels
- [PROV-O DSL Guide](prov-o-dsl-guide.md) - PROV-O generation, use, attribution, time
- [Metadata & geometry DSLs](metadata-vocabulary-dsls.md) - DCAT, DCTerms, VoID, GeoSPARQL, OWL-Time
- [BFO DSL Guide](bfo-dsl-guide.md) - BFO / RO instance assertions (parthood, participation, location)
- [OWL DSL Guide](owl-dsl-guide.md) - Working with OWL ontologies
- [SHACL DSL Guide](shacl-dsl-guide.md) - Creating and using SHACL shapes

### **Advanced Topics**
- [Transactions](transactions.md) - Transaction management and isolation
- [Repository Manager](repository-manager.md) - Repository lifecycle and configuration
- [Testing RDF graphs](../guides/how-to-test-rdf-graphs.md) - `rdf-testkit` assertions and `kastor-rdf` CLI
- [Typed SPARQL bindings & Flow](../guides/how-to-sparql-bindings-and-flows.md) - `getAs` / `Flow` over `SELECT` and streaming parse

## 🎯 Quick Navigation

### **Getting Started with the API**
1. **Start Here**: [Core API](core-api.md) - Understand the fundamental interfaces
2. **Learn DSL**: [Compact DSL Guide](compact-dsl-guide.md) - Master the query DSL
3. **Explore**: [API Reference](api-reference.md) - Browse the complete API

### **By Use Case**
- **Querying Data**: [Core API](core-api.md) → [Compact DSL Guide](compact-dsl-guide.md)
- **Working with Vocabularies**: [RDFS DSL Guide](rdfs-dsl-guide.md) → [SKOS DSL Guide](skos-dsl-guide.md) / [Metadata & geometry DSLs](metadata-vocabulary-dsls.md) / [PROV-O DSL Guide](prov-o-dsl-guide.md) / [BFO DSL Guide](bfo-dsl-guide.md) / [OWL DSL Guide](owl-dsl-guide.md)
- **Validation**: [SHACL DSL Guide](shacl-dsl-guide.md)
- **Data Integrity**: [Transactions](transactions.md)

## 📚 Related Documentation

- [Getting Started](../getting-started/README.md) - Setup and basic usage
- [Concepts](../concepts/README.md) - RDF fundamentals and semantic concepts
- [Guides](../guides/README.md) - Practical how-to guides
- [Reference](../reference/README.md) - Detailed reference documentation

