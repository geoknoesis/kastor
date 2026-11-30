plugins {
  id("maven-publish")
}

dependencies {
  // The shared internals of the providers (marker types, sandbox limits) need the Kotlin stdlib only, except the
  // regular expressions of sandboxed queries and SHACL shapes, which run on RE2/J (linear time, BSD-3-Clause).
  implementation(libs.re2j)
}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
  compilerOptions {
    freeCompilerArgs.add("-Xexplicit-api=strict")
  }
}

// Internal SPARQL lexer, regex, initial-binding, and sandbox helpers are shared between Kastor providers only
// and are not part of the supported public ABI.
kotlin {
  compilerOptions { optIn.add("com.geoknoesis.kastor.rdf.sparql.internal.InternalSparqlContractApi") }
  @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
  abiValidation {
    filters {
      exclude {
        byNames.add("com.geoknoesis.kastor.rdf.sparql.internal.**")
        annotatedWith.add("com.geoknoesis.kastor.rdf.sparql.internal.InternalSparqlContractApi")
      }
    }
  }
}

tasks.named<org.gradle.jvm.tasks.Jar>("javadocJar") {
  from(file("src/main/javadoc"))
}

publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      artifact(tasks.named("sourcesJar"))
      artifact(tasks.named("javadocJar"))

      groupId = project.group.toString()
      artifactId = "rdf-sparql-contract"
      version = project.version.toString()
    }
  }
}
