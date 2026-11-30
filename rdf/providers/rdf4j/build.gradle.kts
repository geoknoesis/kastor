plugins {
  kotlin("jvm")
  `java-library`
  id("maven-publish")
}

// Upstream LZ4 relocated; exclude the old capability to avoid a duplicate provider.
configurations.configureEach { exclude(group = "org.lz4", module = "lz4-java") }

dependencies {
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.slf4j.api)
  testImplementation(libs.junit.params)

  implementation(libs.rdf4j.common.exception)
  // KastorEvaluationStrategy (per-query custom functions) builds on the evaluation strategy API and its iterations.
  implementation(libs.rdf4j.common.iterator)
  implementation(libs.rdf4j.common.order)
  implementation(libs.rdf4j.common.transaction)
  api(libs.rdf4j.model.api)
  implementation(libs.rdf4j.model.vocabulary)
  implementation(libs.rdf4j.model)
  implementation(libs.rdf4j.query)
  implementation(libs.rdf4j.queryalgebra.evaluation)
  implementation(libs.rdf4j.queryalgebra.model)
  implementation(libs.rdf4j.queryparser.api)
  implementation(libs.rdf4j.queryparser.sparql)
  implementation(libs.rdf4j.rio.api)
  implementation(libs.rdf4j.sail.api)

  runtimeOnly(libs.lz4.java)
  api(project(":rdf:core"))
  implementation(project(":rdf:sparql-contract"))
  api(project(":rdf:shacl-validation"))
  api(libs.rdf4j.repository.api)
  implementation(libs.rdf4j.repository.sail)
  implementation(libs.rdf4j.sail.memory)
  implementation(libs.rdf4j.sail.nativerdf)
  implementation(libs.rdf4j.sail.inferencer)
  implementation(libs.rdf4j.shacl)

  implementation(libs.rdf4j.rio.jsonld)
  implementation(libs.hasmac.jsonld)
  // Rdf4jJsonLd: Titanium's expansion reports the keys that expand to no IRI (the hasmac fork drops them silently).
  implementation(libs.titanium.jsonld)
  // Rdf4jJsonLd hands the expanded document (jakarta.json values) to the shared JsonLdExpandedCheck of :rdf:core;
  // the JSON-LD processors bring both jars, and both carry the jakarta.json classes it uses.
  implementation(libs.jakarta.json.api)
  implementation(libs.jakarta.json)
  runtimeOnly(libs.rdf4j.rio.turtle)
  runtimeOnly(libs.rdf4j.rio.rdfxml)
  runtimeOnly(libs.rdf4j.rio.n3)
  runtimeOnly(libs.rdf4j.rio.trig)
  runtimeOnly(libs.rdf4j.rio.nquads)
  // Initial-binding parity tests compare rows with the Jena provider.
  testImplementation(project(":rdf:jena"))
  // A remote SPARQL endpoint store, for the refusal of sandboxed queries on stores Kastor did not create.
  testImplementation(libs.rdf4j.repository.sparql)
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
      artifactId = "rdf-rdf4j"
      version = project.version.toString()
    }
  }
}
