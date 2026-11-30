plugins {
  kotlin("jvm")
  `java-library`
  id("maven-publish")
}

dependencies {
  testImplementation(libs.jena.arq)
  testImplementation(libs.jena.core)
  implementation(project(":rdf:sparql-contract"))

  api(project(":rdf:core"))
  testImplementation(project(":rdf:jena"))
  // Tests only: the reference parser the streaming result decoder (JsonBindingRows) is compared with.
  // The adapter itself has no JSON library, so consumers of rdf-sparql do not get one from it.
  testImplementation(libs.kotlinx.serialization.json)
}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
  compilerOptions {
    freeCompilerArgs.add("-Xexplicit-api=strict")
  }
}

kotlin { compilerOptions { optIn.add("com.geoknoesis.kastor.rdf.sparql.internal.InternalSparqlContractApi") } }

publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      artifact(tasks.named("sourcesJar"))
      artifact(tasks.named("javadocJar"))

      groupId = project.group.toString()
      artifactId = "rdf-sparql"
      version = project.version.toString()
    }
  }
}
