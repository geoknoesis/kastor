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

tasks.test {
  systemProperty("kastor.soak.report", layout.buildDirectory.file("reports/native-soak.csv").get().asFile.absolutePath)
}

dependencies {
  implementation(libs.slf4j.api)

  api(project(":rdf:core"))
  testRuntimeOnly(project(":rdf:jena"))
  implementation(libs.jakarta.json)
  implementation(libs.onnxruntime)
}

publishing {
  publications {
    create<MavenPublication>("maven") {
      from(components["java"])
      artifact(tasks.named("sourcesJar"))
      artifact(tasks.named("javadocJar"))

      groupId = project.group.toString()
      artifactId = "onto-quality-embed"
      version = project.version.toString()
    }
  }
}
