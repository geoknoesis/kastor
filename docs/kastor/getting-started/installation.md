# 🏗️ Installation Guide

> **Not yet on Maven Central.** Kastor artifacts are not published yet. Build from source and install locally with `./gradlew publishToMavenLocal` (then add `mavenLocal()` to your repositories), or use a composite build with [explicit artifact substitutions](installation.md#consume-the-development-source). The version shown (`0.3.0-SNAPSHOT`) is defined once in the root `gradle.properties`.

This guide will walk you through installing and setting up Kastor RDF in your Kotlin project.

## 📋 Table of Contents

- [Prerequisites](#-prerequisites)
- [Quick Installation](#-quick-installation)
- [Build System Setup](#-build-system-setup)
- [IDE Configuration](#-ide-configuration)
- [Backend Selection](#-backend-selection)
- [Verification](#-verification)
- [Troubleshooting](#-troubleshooting)

## 🎯 Prerequisites

Before installing Kastor RDF, ensure you have:

### Required Software

- **Kotlin 2.4 or newer**. The build and examples use Kotlin 2.4.21. [Download Kotlin](https://kotlinlang.org/docs/command-line.html).
- **Java 21+** - [Download from oracle.com](https://www.oracle.com/java/technologies/downloads/) or [OpenJDK](https://adoptium.net/)
- **Build System** - Gradle (recommended) or Maven

### Optional Software

- **IDE** - IntelliJ IDEA, Eclipse, or VS Code with Kotlin support
- **Git** - For version control

### Verify Your Setup

```bash
# Check Kotlin version
kotlinc -version

# Check Java version
java -version

# Check Gradle version (if using Gradle)
gradle --version
```

## Consume the development source

The examples use the source version in `gradle.properties`. For Maven-local
consumption, run `./gradlew publishToMavenLocal` in the matching Kastor checkout
and include `mavenLocal()` in the consumer's repositories. Maven Central alone
cannot resolve the unpublished snapshot.

For a composite build, put the following in the consumer's `settings.gradle.kts`
and adjust `../kastor` to the checkout location. Explicit substitution is needed
because Maven artifact IDs differ from Gradle project names. This minimal mapping
covers core and both local store adapters; add mappings for other modules using
the [repository architecture](../concepts/architecture.md).

<!-- doc-example: source-consumer-settings -->
```kotlin
pluginManagement {
    repositories { gradlePluginPortal(); mavenCentral() }
}
rootProject.name = "kastor-doc-consumer"
includeBuild("../kastor") {
    dependencySubstitution {
        substitute(module("com.geoknoesis.kastor:rdf-core")).using(project(":rdf:core"))
        substitute(module("com.geoknoesis.kastor:rdf-sparql-contract")).using(project(":rdf:sparql-contract"))
        substitute(module("com.geoknoesis.kastor:rdf-jena")).using(project(":rdf:jena"))
        substitute(module("com.geoknoesis.kastor:rdf-rdf4j")).using(project(":rdf:rdf4j"))
    }
}
```

Use this with the consumer build and application in the
[complete quickstart](quick-start.md). Do not rely on a bare `includeBuild`
to substitute every renamed artifact automatically.

## 🚀 Quick Installation

### 1. Add Dependencies (Recommended: `kastor-bom` & Starters)

Add the `kastor-bom` platform to your `build.gradle.kts` so all 21 Apache-2.0 Kastor libraries share one pinned version. For zero-ceremony setup, use a one-dependency starter (`kastor-jena-starter`, `kastor-rdf4j-starter`, and/or `kastor-spring-boot-starter`), or pick individual modules:

```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
}

dependencies {
    // Align all Apache-2.0 Kastor library artifacts to one version
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))

    // Fastest start — one-dependency starter (bundles rdf-core, backend, rdf-sparql, rdf-shacl-validation):
    implementation("com.geoknoesis.kastor:kastor-jena-starter")
    // Or Eclipse RDF4J starter:
    // implementation("com.geoknoesis.kastor:kastor-rdf4j-starter")
    // Optional: Spring Boot 3 auto-configuration (`kastor.*` properties + Actuator health indicator):
    // implementation("com.geoknoesis.kastor:kastor-spring-boot-starter")

    // Or assemble granularly:
    // implementation("com.geoknoesis.kastor:rdf-core")
    // implementation("com.geoknoesis.kastor:rdf-jena")    // Apache Jena 6.2.0 backend
    // implementation("com.geoknoesis.kastor:rdf-rdf4j")   // Eclipse RDF4J 5.3.2 backend
    // implementation("com.geoknoesis.kastor:rdf-sparql-lang")
    // implementation("com.geoknoesis.kastor:rdf-shacl-dsl")
    // implementation("com.geoknoesis.kastor:rdf-shacl-validation")
    // implementation("com.geoknoesis.kastor:rdf-reasoning")
    // implementation("com.geoknoesis.kastor:rdf-jena-reasoning")
    // implementation("com.geoknoesis.kastor:rdf-rdf4j-reasoning")
}

repositories {
    mavenLocal()   // matching 0.3.0-SNAPSHOT artifacts installed from source
    mavenCentral() // published releases via Maven Central Portal (https://central.sonatype.com/)
}
```

> **Modules excluded from `kastor-bom`:**
> - **Build-time artifacts:** declare the KSP code generator explicitly with `ksp("com.geoknoesis.kastor:kastor-gen-processor:0.3.0-SNAPSHOT")` and apply the Gradle plugin via `plugins { id("com.geoknoesis.kastor.gen") version "0.3.0-SNAPSHOT" }` (resolved from the [Gradle Plugin Portal](https://plugins.gradle.org/) for releases, or `mavenLocal()` for local snapshots).
> - **Optional LGPL-carrying reasoner:** `com.geoknoesis.kastor:rdf-reasoning-hermit:0.3.0-SNAPSHOT` is intentionally excluded from `kastor-bom` because its runtime dependencies carry LGPL-3.0 / LGPL-2.1(+) terms (see `META-INF/LGPL-DEPENDENCIES-NOTICE`). Add it only with an explicit version when you opt into OWL 2 DL reasoning with HermiT.

### 2. Import the API

```kotlin
import com.geoknoesis.kastor.rdf.*
```

### 3. Test Installation

Create a simple test file:

```kotlin
fun main() {
    val repo = Rdf.memory()
    println("✅ Kastor RDF installed successfully!")
    repo.close()
}
```

<a id="-build-system-setup"></a>

## 🏗️ Build System Setup

### Gradle (Recommended)

#### Basic Setup

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.4.21"
    application
}

group = "com.example"
version = "1.0.0"

repositories {
    mavenLocal() // matching snapshots installed from source
    mavenCentral()
}

dependencies {
    // Core API
    implementation("com.geoknoesis.kastor:rdf-core:0.3.0-SNAPSHOT")
    
    // Backends
    implementation("com.geoknoesis.kastor:rdf-jena:0.3.0-SNAPSHOT")
    implementation("com.geoknoesis.kastor:rdf-rdf4j:0.3.0-SNAPSHOT")

    // SPARQL query DSL — uncomment if you use select {} / com.geoknoesis.kastor.rdf.sparql.lang.*
    // implementation("com.geoknoesis.kastor:rdf-sparql-lang:0.3.0-SNAPSHOT")
    // SHACL shapes DSL (shacl {}, Rdf.shacl) — pulls rdf-sparql-lang transitively
    // implementation("com.geoknoesis.kastor:rdf-shacl-dsl:0.3.0-SNAPSHOT")
    
    // Testing
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("MainKt")
}

tasks.test {
    useJUnitPlatform()
}
```

#### Advanced Gradle Configuration

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.4.21"
    application
    kotlin("plugin.serialization") version "2.4.21"
}

group = "com.example"
version = "1.0.0"

repositories {
    mavenLocal()   // matching snapshots installed from source
    mavenCentral() // published releases via Maven Central Portal (https://central.sonatype.com/)
}

dependencies {
    // Align all Apache-2.0 Kastor modules
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))

    // Core API
    implementation("com.geoknoesis.kastor:rdf-core")

    // Backends
    implementation("com.geoknoesis.kastor:rdf-jena")
    implementation("com.geoknoesis.kastor:rdf-rdf4j")

    // implementation("com.geoknoesis.kastor:rdf-sparql-lang")
    // implementation("com.geoknoesis.kastor:rdf-shacl-dsl")

    // Additional dependencies
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.12.0")

    // Testing
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
}

application {
    mainClass.set("MainKt")
}

tasks.test {
    useJUnitPlatform()
}

// Kotlin configuration
kotlin {
    jvmToolchain(21)
}

// Java configuration
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}
```

#### Kastor Gen Gradle Plugin (`com.geoknoesis.kastor.gen`)

For ontology-driven code generation, resolve the Gradle plugin from the [Gradle Plugin Portal](https://plugins.gradle.org/) (plus `mavenLocal()` while testing local `0.3.0-SNAPSHOT` builds):

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        mavenLocal() // only needed for local 0.3.0-SNAPSHOT builds
        gradlePluginPortal()
        mavenCentral()
    }
}
```

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.4.21"
    id("com.google.devtools.ksp") version "2.3.13"
    id("com.geoknoesis.kastor.gen") version "0.3.0-SNAPSHOT"
}

dependencies {
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
    implementation("com.geoknoesis.kastor:rdf-core")
    implementation("com.geoknoesis.kastor:kastor-gen-runtime")
    ksp("com.geoknoesis.kastor:kastor-gen-processor:0.3.0-SNAPSHOT")
}
```

### Maven

#### Basic Setup (Using `kastor-bom`)

```xml
<!-- pom.xml -->
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 
         http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.example</groupId>
    <artifactId>kastor-rdf-example</artifactId>
    <version>1.0.0</version>

    <properties>
        <maven.compiler.source>21</maven.compiler.source>
        <maven.compiler.target>21</maven.compiler.target>
        <kotlin.version>2.4.21</kotlin.version>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    </properties>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>com.geoknoesis.kastor</groupId>
                <artifactId>kastor-bom</artifactId>
                <version>0.3.0-SNAPSHOT</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <dependencies>
        <!-- Core API -->
        <dependency>
            <groupId>com.geoknoesis.kastor</groupId>
            <artifactId>rdf-core</artifactId>
        </dependency>

        <!-- Jena Backend -->
        <dependency>
            <groupId>com.geoknoesis.kastor</groupId>
            <artifactId>rdf-jena</artifactId>
        </dependency>

        <!-- RDF4J Backend -->
        <dependency>
            <groupId>com.geoknoesis.kastor</groupId>
            <artifactId>rdf-rdf4j</artifactId>
        </dependency>

        <!-- Testing -->
        <dependency>
            <groupId>org.jetbrains.kotlin</groupId>
            <artifactId>kotlin-test</artifactId>
            <version>${kotlin.version}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <sourceDirectory>${project.basedir}/src/main/kotlin</sourceDirectory>
        <testSourceDirectory>${project.basedir}/src/test/kotlin</testSourceDirectory>
        
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.11.0</version>
                <executions>
                    <execution>
                        <id>compile</id>
                        <phase>compile</phase>
                        <goals>
                            <goal>compile</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
            
            <plugin>
                <groupId>org.jetbrains.kotlin</groupId>
                <artifactId>kotlin-maven-plugin</artifactId>
                <version>${kotlin.version}</version>
                <executions>
                    <execution>
                        <id>compile</id>
                        <phase>compile</phase>
                        <goals>
                            <goal>compile</goal>
                        </goals>
                    </execution>
                    <execution>
                        <id>test-compile</id>
                        <phase>test-compile</phase>
                        <goals>
                            <goal>test-compile</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

## 💻 IDE Configuration

### IntelliJ IDEA

#### Setup Steps

1. **Open Project**
   - Open your project in IntelliJ IDEA
   - If using Gradle, let IntelliJ import the Gradle project

2. **Configure Kotlin**
   - Go to `File → Settings → Languages & Frameworks → Kotlin`
   - Ensure Kotlin is properly configured

3. **Import Dependencies**
   - Wait for Gradle/Maven to sync
   - Verify dependencies are resolved in `External Libraries`

4. **Create Run Configuration**
   - Go to `Run → Edit Configurations`
   - Add new `Kotlin` configuration
   - Set main class to your main function

#### Recommended Plugins

- **Kotlin** (built-in)
- **Gradle** (built-in)
- **Maven** (built-in)
- **Rainbow Brackets** (optional)
- **String Manipulation** (optional)

### Eclipse

#### Setup Steps

1. **Install Kotlin Plugin**
   - Go to `Help → Eclipse Marketplace`
   - Search for "Kotlin" and install the plugin

2. **Import Project**
   - `File → Import → Existing Gradle Project` or `Existing Maven Project`
   - Select your project directory

3. **Configure Build Path**
   - Right-click project → `Properties → Java Build Path`
   - Ensure Kotlin source folders are included

### VS Code

#### Setup Steps

1. **Install Extensions**
   - Kotlin Language (by mathiasfrohlich)
   - Kotlin Extension Pack
   - Gradle for Java

2. **Configure Settings**
   ```json
   {
     "kotlin.languageServer.enabled": true,
     "kotlin.debugAdapter.enabled": true,
     "kotlin.trace.server": "messages"
   }
   ```

## 🎯 Backend Selection

Kastor RDF supports multiple backends. Choose based on your needs:

### Apache Jena Backend

**Best for**: General-purpose RDF applications, complex reasoning

```kotlin
dependencies {
    implementation("com.geoknoesis.kastor:rdf-jena:0.3.0-SNAPSHOT")
}
```

**Features**:
- In-memory and TDB2 storage
- RDFS and OWL reasoning
- Advanced query optimization
- Large dataset support

### Eclipse RDF4J Backend

**Best for**: Enterprise applications, high performance

```kotlin
dependencies {
    implementation("com.geoknoesis.kastor:rdf-rdf4j:0.3.0-SNAPSHOT")
}
```

**Features**:
- In-memory and native storage
- Excellent performance
- Enterprise features
- SPARQL endpoint support

### Using Multiple Backends

You can include both backends and choose at runtime:

```kotlin
dependencies {
    implementation("com.geoknoesis.kastor:rdf-jena:0.3.0-SNAPSHOT")
    implementation("com.geoknoesis.kastor:rdf-rdf4j:0.3.0-SNAPSHOT")
}
```

```kotlin
// Choose backend at runtime
val jenaRepo = Rdf.repository { 
    providerId = "jena"
    variantId = "memory"
}
val rdf4jRepo = Rdf.repository { 
    providerId = "rdf4j"
    variantId = "memory"
}
```

## ✅ Verification

### 1. Basic Test

Create a simple test to verify installation:

```kotlin
import com.geoknoesis.kastor.rdf.*

fun main() {
    println("🚀 Testing Kastor RDF Installation...")
    
    try {
        // Test repository creation
        val repo = Rdf.memory()
        val namePred = iri("http://example.org/person/name")
        println("✅ Repository created successfully")
        
        // Test data addition
        repo.add {
            val person = iri("http://example.org/person/test")
            person[namePred] = "Test User"
        }
        println("✅ Data added successfully")
        
        // Test query
        val results = repo.select(SparqlSelectQuery("""
            SELECT ?name WHERE { 
                ?person ${namePred} ?name 
            }
        """))
        
        val count = results.count()
        println("✅ Query executed successfully: $count results")
        
        // Test cleanup
        repo.close()
        println("✅ Repository closed successfully")
        
        println("\n🎉 Kastor RDF is working perfectly!")
        
    } catch (e: Exception) {
        println("❌ Installation test failed: ${e.message}")
        e.printStackTrace()
    }
}
```

### 2. Backend Test

Test specific backends:

```kotlin
fun testBackends() {
    println("🧪 Testing Backends...")
    
    // Test Jena
    try {
        val jenaRepo = Rdf.repository { 
            providerId = "jena"
            variantId = "memory"
        }
        val namePred = iri("http://example.org/person/name")
        jenaRepo.add {
            val person = iri("http://example.org/person/jena")
            person[namePred] = "Jena User"
        }
        println("✅ Jena backend working")
        jenaRepo.close()
    } catch (e: Exception) {
        println("❌ Jena backend failed: ${e.message}")
    }
    
    // Test RDF4J
    try {
        val rdf4jRepo = Rdf.repository { 
            providerId = "rdf4j"
            variantId = "memory"
        }
        val namePred = iri("http://example.org/person/name")
        rdf4jRepo.add {
            val person = iri("http://example.org/person/rdf4j")
            person[namePred] = "RDF4J User"
        }
        println("✅ RDF4J backend working")
        rdf4jRepo.close()
    } catch (e: Exception) {
        println("❌ RDF4J backend failed: ${e.message}")
    }
}
```

### 3. Performance Test

Test performance with larger datasets:

```kotlin
fun performanceTest() {
    println("⚡ Performance Test...")
    
    val repo = Rdf.memory()
    val namePred = iri("http://example.org/person/name")
    val agePred = iri("http://example.org/person/age")
    val startTime = System.currentTimeMillis()
    
    // Add 1000 triples
    repo.add {
        for (i in 1..1000) {
            val person = iri("http://example.org/person/person$i")
            person[namePred] = "Person $i"
            person[agePred] = 20 + (i % 50)
        }
    }
    
    val addTime = System.currentTimeMillis() - startTime
    println("✅ Added 1000 triples in ${addTime}ms")
    
    // Query test
    val queryStart = System.currentTimeMillis()
    val results = repo.select(SparqlSelectQuery("""
        SELECT ?name ?age WHERE { 
            ?person ${namePred} ?name ;
                    ${agePred} ?age 
        }
    """))
    
    val queryTime = System.currentTimeMillis() - queryStart
    println("✅ Queried ${results.count()} results in ${queryTime}ms")
    
    repo.close()
}
```

## 🔧 Troubleshooting

### Common Issues

#### 1. Dependency Resolution Failures

**Problem**: Cannot resolve dependencies

**Solution**:
```kotlin
// Check repositories
repositories {
    mavenLocal()   // matching 0.3.0-SNAPSHOT artifacts installed from source via ./gradlew publishToMavenLocal
    mavenCentral() // published releases via Maven Central Portal (https://central.sonatype.com/)
    // Maven Central Portal snapshots endpoint (if needed for other snapshot dependencies):
    // maven { url = uri("https://central.sonatype.com/repository/maven-snapshots/") }
}

// Prefer kastor-bom to keep all Apache-2.0 Kastor modules on one version
dependencies {
    implementation(platform("com.geoknoesis.kastor:kastor-bom:0.3.0-SNAPSHOT"))
    implementation("com.geoknoesis.kastor:rdf-core")
}
```

#### 2. Kotlin Version Conflicts

**Problem**: Kotlin version mismatch

**Solution**:
```kotlin
// Use consistent Kotlin version
plugins {
    kotlin("jvm") version "2.4.21"
}

dependencies {
    // Ensure all Kotlin dependencies use same version
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.4.21")
}
```

#### 3. Java Version Issues

**Problem**: Java version incompatibility

**Solution**:
```kotlin
// Set Java toolchain
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

```

Or in Maven:

```xml
<properties>
    <maven.compiler.source>21</maven.compiler.source>
    <maven.compiler.target>21</maven.compiler.target>
</properties>
```

#### 4. IDE Issues

**Problem**: IDE doesn't recognize Kotlin

**Solution**:
- Restart IDE
- Invalidate caches and restart
- Re-import project
- Check Kotlin plugin installation

#### 5. Runtime Errors

**Problem**: `ClassNotFoundException` or similar

**Solution**:
- Check that all dependencies are included
- Ensure correct backend is selected
- Verify classpath includes all required JARs

### Getting Help

If you encounter issues:

1. **Check the logs** for detailed error messages
2. **Verify prerequisites** are met
3. **Try the verification tests** above
4. **Check GitHub Issues** for known problems
5. **Ask for help** in GitHub Discussions

## 🎯 Next Steps

After successful installation:

1. **[Quick Start Guide](quick-start.md)** - Get up and running in Kotlin
2. **[Java 21 Quick Start](java-quickstart.md)** - Pure Java 21 usage with `RdfJava`
3. **[Spring Boot 3 Quick Start](spring-boot-quickstart.md)** - Wiring `RdfRepository`, REST content negotiation, and transactions in Spring Boot
4. **[RDF Fundamentals](../concepts/rdf-fundamentals.md)** - Learn RDF basics
5. **[Examples](../examples/README.md)** - Explore code examples
6. **[Compact DSL Guide](../api/compact-dsl-guide.md)** - DSL reference

## 🤝 Need Help?

- **Documentation**: [Documentation hub](../../README.md)
- **Examples**: [Examples](../examples/README.md)
- **Issues**: [GitHub Issues](https://github.com/geoknoesis/kastor/issues)
- **Discussions**: [GitHub Discussions](https://github.com/geoknoesis/kastor/discussions)

---

**🎉 Congratulations! You've successfully installed Kastor RDF and are ready to build amazing RDF applications!**



