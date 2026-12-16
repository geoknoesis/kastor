plugins {
    id("maven-publish")
}

dependencies {
    api(project(":rdf:core"))
    api(project(":rdf:rdf4j"))
    api(project(":rdf:sparql"))
    api(project(":rdf:shacl-validation"))
}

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
            artifactId = "kastor-rdf4j-starter"
            version = project.version.toString()
        }
    }
}
