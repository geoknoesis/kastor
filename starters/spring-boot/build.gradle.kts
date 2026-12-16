plugins {
    id("maven-publish")
}

dependencies {
    api(project(":rdf:core"))
    api(libs.spring.boot)
    api(libs.spring.boot.autoconfigure)
    api(libs.spring.context)
    compileOnly(libs.spring.boot.actuator)

    testImplementation(libs.spring.boot.test)
    testImplementation(libs.spring.boot.actuator)
    testImplementation(libs.assertj.core)
    testImplementation(project(":rdf:jena"))
    testImplementation(project(":rdf:rdf4j"))
    testImplementation(project(":rdf:sparql"))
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
            artifactId = "kastor-spring-boot-starter"
            version = project.version.toString()
        }
    }
}
