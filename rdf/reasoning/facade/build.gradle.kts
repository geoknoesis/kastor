plugins {
    kotlin("jvm")
    `java-library`
    id("maven-publish")
}

dependencies {
    api(project(":rdf:core"))

    testImplementation(libs.kotlinx.coroutines.test)

}

// Enforce strict explicit API on *main* sources only; tests do not need
// explicit visibility modifiers and return types on every declaration.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").configure {
    compilerOptions {
        freeCompilerArgs.add("-Xexplicit-api=strict")
    }
}

// The shared XSD lexical parsers of :rdf:core (com.geoknoesis.kastor.rdf.xsd) are internal Kastor API.
kotlin { compilerOptions { optIn.add("com.geoknoesis.kastor.rdf.InternalKastorApi") } }

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifact(tasks.named("sourcesJar"))
            artifact(tasks.named("javadocJar"))

            groupId = project.group.toString()
            artifactId = "rdf-reasoning"
            version = project.version.toString()
        }
    }
}
