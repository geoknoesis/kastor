plugins {
  id("maven-publish")
}

dependencies {
  testImplementation(libs.jena.core)
  implementation(project(":rdf:sparql-contract"))

  api(project(":rdf:core"))
  api(libs.kotlinx.coroutines.core)
  testRuntimeOnly(project(":rdf:jena"))
  // Rendered queries/updates/Turtle are validated with Jena's parsers in tests.
  testImplementation(libs.jena.arq)
}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
  compilerOptions {
    freeCompilerArgs.add("-Xexplicit-api=strict")
  }
}

// Shared internal parsers and lexical helpers of :rdf:core and :rdf:sparql-contract.
kotlin {
  compilerOptions {
    optIn.add("com.geoknoesis.kastor.rdf.InternalKastorApi")
    optIn.add("com.geoknoesis.kastor.rdf.sparql.internal.InternalSparqlContractApi")
  }
}

publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      artifact(tasks.named("sourcesJar"))
      artifact(tasks.named("javadocJar"))

      groupId = project.group.toString()
      artifactId = "rdf-sparql-lang"
      version = project.version.toString()
    }
  }
}
