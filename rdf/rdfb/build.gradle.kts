plugins {
  id("maven-publish")
}

dependencies {
  api(project(":rdf:core"))
}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
  compilerOptions {
    freeCompilerArgs.add("-Xexplicit-api=strict")
  }
}

publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      artifact(tasks.named("sourcesJar"))
      artifact(tasks.named("javadocJar"))
      artifactId = "rdf-rdfb"
      pom.description.set("Pure-Kotlin RDF 1.2 Binary Format (RDF-B 1.2) Compact and Indexed encoder, decoder, and query engine.")
    }
  }
}
