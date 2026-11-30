// Applied by the owning example module. Source selections live beside that module.
val documentationRoot = rootProject.layout.projectDirectory
val documentationManifest = layout.projectDirectory.file("documentation-examples.json")
val documentationOutput = layout.buildDirectory.dir("generated/documentation")
val documentationPython = providers.gradleProperty("kastor.python").getOrElse(
  if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
)
val extractDocumentationExamples = tasks.register<Exec>("generateDocumentationExamples") {
  group = "verification"
  description = "Extract reviewed examples directly from Markdown, with no copied source mirror."
  inputs.file(documentationManifest)
  inputs.file(rootProject.file("scripts/extract-doc-examples.py"))
  inputs.files(rootProject.fileTree(".") {
    include("**/*.md")
    exclude("**/build/**", ".git/**", ".gradle/**", "docs/_site/**")
  })
  outputs.dir(documentationOutput)
  commandLine(documentationPython, rootProject.file("scripts/extract-doc-examples.py"),
    "--root", documentationRoot.asFile, "--manifest", documentationManifest.asFile,
    "--output", documentationOutput.get().asFile)
}
tasks.named("compileKotlin") { dependsOn(extractDocumentationExamples) }
val verifyDocumentationExamples = tasks.register<JavaExec>("verifyDocumentationExamples") {
  group = "verification"
  description = "Execute local documentation examples after compiling the exact selected source blocks."
  dependsOn(tasks.named("classes"))
  classpath = project.extensions.getByType<SourceSetContainer>().named("main").get().runtimeClasspath
  mainClass.set("documentation.generated.DocumentationExamples")
  maxHeapSize = "512m"
}
tasks.named("check") { dependsOn(verifyDocumentationExamples) }
