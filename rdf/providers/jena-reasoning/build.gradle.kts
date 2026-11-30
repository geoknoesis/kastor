plugins {
  kotlin("jvm")
  `java-library`
  id("maven-publish")
}

dependencies {
  implementation(libs.jena.core)
  api(project(":rdf:core"))

  implementation(project(":rdf:jena"))
  api(project(":rdf:reasoning"))
  runtimeOnly(libs.jena.arq)
  // Cross-provider parity tests (ReasonerAxiomParityTest).
  testImplementation(project(":rdf:rdf4j-reasoning"))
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

      groupId = project.group.toString()
      artifactId = "rdf-jena-reasoning"
      version = project.version.toString()
    }
  }
}
