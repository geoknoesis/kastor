# Kastor Examples

This directory contains comprehensive examples demonstrating various features and use cases of the Kastor framework.

## 🎯 Available Examples

### 1. **Hello World** (`hello-world/`)
A simple, runnable example demonstrating basic Kastor RDF operations:
- Creating an RDF repository
- Adding RDF data using the DSL
- Querying the data
- Serializing the graph

**Run it:**
```bash
./gradlew helloWorld
```

### 2. **Hello Codegen** (`hello-codegen/`)
A minimal example demonstrating Kastor Gen code generation:
- Defining a simple SHACL shape
- Generating Kotlin interfaces from SHACL
- Using the generated interfaces

**Run it:**
```bash
./gradlew helloCodegen
```

**To enable code generation:**
```bash
# Uncomment the @Rdf / @file:Rdf annotation in HelloCodegen.kt
# Then run:
./gradlew :examples:hello-codegen:kspKotlin
./gradlew helloCodegen
```

### 3. **DCAT-US 3.0 Kastor Gen Example** (`dcat-us/`)
Demonstrates how to use Kastor Gen to generate interfaces, wrappers, and vocabulary from DCAT-US 3.0 SHACL shapes.

**Features:**
- Automatic code generation from SHACL shapes
- Type-safe DCAT-US interfaces and data classes
- Builder patterns and DSL support
- SHACL validation integration
- Government data catalog compliance

**Key Files:**
- `DCAT_US_Example.kt` - Main example implementation
- `DCAT_US_Generated_Example.kt` - Example using interfaces generated from SHACL shapes
- `build.gradle.kts` - Kastor Gen KSP configuration

**Usage (from repository root):**
```bash
./gradlew :examples:dcat-us:runGeneratedExample
./gradlew :examples:dcat-us:run
```

### 4. **DCAT Catalog Workshop** (`dcat-catalog-workshop/`)
Runnable hands-on workshop teaching Kastor RDF and Kastor Gen on a DCAT catalog → dataset → distribution workflow:
- Part A: Hand-written RDF DSL (`dcat`, `dcterms`, `voidMeta`) and Kotlin SPARQL query DSL
- Part B: `@Rdf` / `@file:Rdf` domain interfaces, KSP-generated wrappers, and `materialize<WorkshopCatalog>()`

**Usage (from repository root):**
```bash
./gradlew :examples:dcat-catalog-workshop:run
./gradlew :examples:dcat-catalog-workshop:runHandRdf
./gradlew :examples:dcat-catalog-workshop:runGenDemo
```

## 🚀 Getting Started

### Prerequisites
- Java 21
- Gradle 9
- Kotlin 2.4 or higher

### Running Examples

1. **Clone the repository**:
   ```bash
   git clone https://github.com/geoknoesis/kastor.git
   cd kastor
   ```

2. **Build the project**:
   ```bash
   ./gradlew build
   ```

3. **Run a specific example** (from project root):
   ```bash
   # Quick start examples
   ./gradlew helloWorld      # Basic RDF operations
   ./gradlew helloCodegen    # Code generation example
   
   # Or run specific examples
   ./gradlew :examples:[example-name]:run
   ```

4. **Or run from example directory**:
   ```bash
   cd examples/[example-name]
   ../../gradlew run
   ```

## 📚 Example Categories

### **Kastor Gen Examples**
Examples demonstrating the Kastor Gen code generation capabilities:

- **[DCAT-US 3.0](dcat-us/)** - Government data catalog vocabulary
- More examples coming soon...

### **RDF API Examples**
Examples showing core RDF API usage:

- More examples coming soon...

### **SPARQL Examples**
Examples demonstrating SPARQL 1.2 features:

- More examples coming soon...

### **SHACL Validation Examples**
Examples showing SHACL validation integration:

- More examples coming soon...

## 🔧 Creating New Examples

To create a new example:

1. **Create a new directory**:
   ```bash
   mkdir examples/my-example
   ```

2. **Add to root settings.gradle.kts**:
   ```kotlin
   include(":examples:my-example")
   ```

3. **Set up the build file**:
   ```kotlin
   // examples/my-example/build.gradle.kts
   plugins {
      id("com.google.devtools.ksp") // If using Kastor Gen
   }
   
   dependencies {
       implementation(project(":rdf:core"))
       implementation(project(":kastor-gen:runtime"))
       ksp(project(":kastor-gen:processor")) // If using Kastor Gen
   }
   ```

3. **Create the example code**:
   ```kotlin
   // src/main/kotlin/MyExample.kt
   fun main() {
       // Your example code here
   }
   ```

4. **Add documentation**:
   - Create a `README.md` explaining the example
   - Include usage instructions and key features
   - Add links to related documentation

## 📖 Example Guidelines

### **Code Quality**
- Follow Kotlin coding conventions
- Include comprehensive comments
- Use meaningful variable and function names
- Include error handling where appropriate

### **Documentation**
- Provide clear README files
- Include usage examples
- Explain the purpose and benefits
- Link to related documentation

### **Testing**
- Include unit tests where appropriate
- Test edge cases and error conditions
- Ensure examples work with the latest framework version

### **Dependencies**
- Use the latest stable versions
- Minimize external dependencies
- Document any required setup

## 🤝 Contributing Examples

We welcome contributions of new examples! To contribute:

1. **Fork the repository**
2. **Create your example** following the guidelines above
3. **Test thoroughly** to ensure it works correctly
4. **Submit a pull request** with a clear description

### **Example Ideas**
- Kastor Gen with different vocabularies (Schema.org, Dublin Core, etc.)
- Complex SPARQL query examples
- SHACL validation scenarios
- Integration with popular RDF stores
- Performance benchmarking examples
- Real-world use cases and applications

## 📞 Support

For questions about examples or the Kastor framework:

- **Email**: stephanef@geoknoesis.com
- **Issues**: GitHub Issues
- **Documentation**: [Kastor Docs](../docs/README.md)

## 📄 License

All examples are provided under the same license as the Kastor framework.

---

*Examples are developed by [GeoKnoesis LLC](https://geoknoesis.com) and maintained by Stephane Fellah.*
