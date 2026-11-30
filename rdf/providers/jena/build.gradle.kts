plugins {
  kotlin("jvm")
  `java-library`
  id("maven-publish")
}

dependencies {
  implementation(libs.slf4j.api)
  implementation(libs.titanium.jsonld)
  // JenaJsonLd hands the expanded document (jakarta.json values) to the shared JsonLdExpandedCheck of :rdf:core.
  implementation(libs.jakarta.json)
  testImplementation(libs.junit.params)

  implementation(libs.jena.base)
  api(libs.jena.core)
  implementation(libs.jena.dboe.transaction)

  api(project(":rdf:core"))
  implementation(project(":rdf:sparql-contract"))

  api(libs.jena.arq)
  implementation(libs.jena.tdb2)
}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
  compilerOptions {
    freeCompilerArgs.add("-Xexplicit-api=strict")
  }
}

// Shared internal URL loader from :rdf:core and internal sandbox helpers from :rdf:sparql-contract.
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
      artifactId = "rdf-jena"
      version = project.version.toString()
    }
  }
}

