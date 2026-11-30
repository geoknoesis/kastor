plugins {
    kotlin("jvm")
    `java-library`
    id("maven-publish")
}

dependencies {
  implementation(libs.slf4j.api)

  implementation(libs.owlapi.api)
  implementation(libs.owlapi.apibinding)
  testImplementation(libs.owlapi.impl)

    api(project(":rdf:core"))
    api(project(":rdf:reasoning"))
    // Turtle / RDF/XML round-trip uses Rdf.parse / RdfGraph.serialize (provider SPI).
    runtimeOnly(project(":rdf:jena"))

    // OWL API 4.x + HermiT (versions aligned; isolated to this module).
    implementation(libs.owlapi.distribution)
    implementation(libs.hermit)

    testRuntimeOnly(libs.junit.platform.launcher)
}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
    compilerOptions {
        freeCompilerArgs.add("-Xexplicit-api=strict")
    }
}

tasks.withType<Jar>().configureEach {
    from("NOTICE") {
        into("META-INF")
        rename { "LGPL-DEPENDENCIES-NOTICE" }
    }
}

tasks.test {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifact(tasks.named("sourcesJar"))
            artifact(tasks.named("javadocJar"))

            groupId = project.group.toString()
            artifactId = "rdf-reasoning-hermit"
            version = project.version.toString()
        }
    }
}
