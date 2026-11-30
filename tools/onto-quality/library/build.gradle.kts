plugins {
  kotlin("jvm")
  `java-library`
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
  implementation(libs.jena.core)

  api(project(":rdf:core"))
  api(project(":rdf:shacl-validation"))
  api(libs.kotlinx.coroutines.core)
  implementation(libs.slf4j.api)
  api(project(":rdf:reasoning"))
  // HermiT carries LGPL-3.0 / LGPL-2.1 runtime dependencies and is discovered via ReasonerRegistry SPI only
  // when explicitly added by a consumer; keep it test-only here so LGPL never propagates to published artifacts.
  testRuntimeOnly(project(":rdf:reasoning-hermit"))
  implementation(project(":rdf:jena"))
  implementation(project(":rdf:jena-reasoning"))
  implementation(libs.jena.arq)
  testImplementation(project(":tools:onto-quality-embed"))
  testImplementation(project(":tools:onto-quality-metrics"))
  testImplementation("org.junit.jupiter:junit-jupiter-params:${libs.versions.junit.get()}")
}

publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      artifact(tasks.named("sourcesJar"))
      artifact(tasks.named("javadocJar"))

      groupId = project.group.toString()
      artifactId = "onto-quality"
      version = project.version.toString()
    }
  }
}
