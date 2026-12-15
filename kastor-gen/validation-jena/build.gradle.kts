plugins {
  id("org.jetbrains.kotlin.jvm")
  id("java-library")
  id("maven-publish")
}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
  compilerOptions {
    freeCompilerArgs.add("-Xexplicit-api=strict")
  }
}

dependencies {
  testImplementation(project(":kastor-gen:validation-rdf4j"))
  testImplementation(project(":rdf:shacl-validation"))
  implementation(libs.jena.arq)
  implementation(libs.jena.core)
  api(project(":rdf:core"))

  api(project(":kastor-gen:runtime"))
  implementation(project(":rdf:jena"))
  
  // Jena SHACL support (internal implementation detail; no Jena types appear in public ABI)
  implementation(libs.jena.shacl)
  
  testImplementation(libs.kotlin.test)

  testRuntimeOnly(libs.junit.platform.launcher)
}

publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      artifactId = "kastor-gen-validation-jena"
      artifact(tasks["sourcesJar"])
      artifact(tasks["javadocJar"])
    }
  }
}
