import groovy.json.JsonGenerator
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Comparator
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

plugins {
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.ksp) apply false
  alias(libs.plugins.kotlin.serialization) apply false
  alias(libs.plugins.jmh) apply false
  alias(libs.plugins.dependency.analysis) apply false
  alias(libs.plugins.dokka)
  alias(libs.plugins.cyclonedx) apply false
}

apply(plugin = "com.autonomousapps.dependency-analysis")
// Root `check` and the repository-level Python gates (complexity ratchet, doc versions, build pins, README imports).
apply(from = "gradle/quality-gates.gradle.kts")

// The version is defined once, in gradle.properties (`version=`). Releases are tagged `vX.Y.Z`.
allprojects {
  group = "com.geoknoesis.kastor"
  // Tool classpaths (including Dokka at root and subprojects) do not see :build-platform.
  // Apply the same security floors to resolvable configurations. None of this is published.
  configurations.configureEach {
    if (isCanBeResolved) {
      // This JVM build already declares kotlin-stdlib. The compatibility common module's metadata
      // only redirects to that same module and contributes no files to a JVM classpath.
      // Scoped to resolvable configurations so published apiElements/runtimeElements POMs stay clean.
      exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-common")
    }
    resolutionStrategy.eachDependency {
      when {
        requested.group.startsWith("com.fasterxml.jackson") -> useVersion(
          if (requested.name == "jackson-annotations") rootProject.libs.versions.jacksonAnnotations.get()
          else rootProject.libs.versions.jackson.get()
        )
        requested.group == "org.jsoup" && requested.name == "jsoup" -> useVersion(rootProject.libs.versions.jsoup.get())
        requested.group == "org.freemarker" && requested.name == "freemarker" -> useVersion(rootProject.libs.versions.freemarker.get())
        requested.group == "org.apache.commons" && requested.name == "commons-lang3" -> useVersion(rootProject.libs.versions.commonsLang3.get())
        requested.group == "org.slf4j" && requested.name == "slf4j-api" -> useVersion(rootProject.libs.versions.slf4j.get())
        requested.group == "org.slf4j" && requested.name == "jcl-over-slf4j" -> useVersion(rootProject.libs.versions.jclSlf4j.get())
        requested.group == "com.github.ben-manes.caffeine" && requested.name == "caffeine" -> useVersion(rootProject.libs.versions.caffeine.get())
        requested.group == "commons-codec" && requested.name == "commons-codec" -> useVersion(rootProject.libs.versions.commonsCodec.get())
        requested.group == "commons-io" && requested.name == "commons-io" -> useVersion(rootProject.libs.versions.commonsIo.get())
        requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-coroutines-") -> useVersion(rootProject.libs.versions.coroutines.get())
        requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-io-") -> useVersion(rootProject.libs.versions.kotlinxIo.get())
        requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-serialization-") -> useVersion(rootProject.libs.versions.kotlinxSerializationJson.get())
        requested.group == "org.reactivestreams" && requested.name == "reactive-streams" -> useVersion(rootProject.libs.versions.reactiveStreams.get())
        requested.group == "io.ktor" -> useVersion(rootProject.libs.versions.ktorclientcore.get())
        requested.group == "io.github.oshai" && requested.name.startsWith("kotlin-logging") -> useVersion(rootProject.libs.versions.kotlinLogging.get())
        requested.group == "org.jetbrains.kotlin" &&
          (requested.name.startsWith("kotlin-stdlib") || requested.name == "kotlin-reflect") -> useVersion(rootProject.libs.versions.kotlin.get())
      }
    }
  }
}

extensions.configure<org.jetbrains.dokka.gradle.DokkaExtension> {
  moduleName.set("Kastor")
  dokkaPublications.named("html") {
    outputDirectory.set(layout.buildDirectory.dir("dokka/html"))
    failOnWarning.set(true)
  }
}

// Lazy map of Gradle project path/name -> published Maven artifactId for CycloneDX SBOM normalization
// and Dokka module naming (populated during configuration before task execution / CC serialization).
val publishedProjectArtifactIds = objects.mapProperty(String::class.java, String::class.java)
val publishedProjectNameToArtifactId = objects.mapProperty(String::class.java, String::class.java)
gradle.projectsEvaluated {
  val byPath = linkedMapOf<String, String>()
  val byNameCandidates = linkedMapOf<String, MutableSet<String>>()
  val byDirCandidates = linkedMapOf<String, MutableSet<String>>()
  for (sub in rootProject.subprojects) {
    if (!sub.plugins.hasPlugin("maven-publish")) continue
    val pub = sub.extensions.findByType(PublishingExtension::class.java)
      ?.publications
      ?.withType(MavenPublication::class.java)
      ?.firstOrNull { !it.name.endsWith("PluginMarkerMaven") }
      ?: continue
    byPath[sub.path] = pub.artifactId
    byNameCandidates.getOrPut(sub.name) { linkedSetOf() }.add(pub.artifactId)
    byDirCandidates.getOrPut(sub.projectDir.name) { linkedSetOf() }.add(pub.artifactId)
  }
  val resolvedNames = linkedMapOf<String, String>()
  for ((dirName, candidates) in byDirCandidates) {
    if (candidates.size == 1) resolvedNames[dirName] = candidates.single()
  }
  for ((projName, candidates) in byNameCandidates) {
    if (candidates.size == 1) resolvedNames[projName] = candidates.single()
  }
  publishedProjectArtifactIds.set(byPath)
  publishedProjectNameToArtifactId.set(resolvedNames)
}

@CacheableTask
abstract class NormalizeCycloneDxSbomTask : DefaultTask() {
  companion object {
    /**
     * Curated SPDX license overrides for upstream Maven POMs whose published license metadata
     * is missing or misclassified by automated scanners (matching NOTICE).
     */
    private val UPSTREAM_LICENSE_OVERRIDES = mapOf(
      "dk.brics.automaton:automaton" to "BSD-2-Clause",
      "org.codehaus.woodstox:stax2-api" to "BSD-2-Clause",
      "gnu.getopt:java-getopt" to "LGPL-2.1-or-later",
      "jaxen:jaxen" to "BSD-3-Clause",
      "com.google.re2j:re2j" to "BSD-3-Clause",
    )
  }

  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val inputJson: RegularFileProperty

  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val inputXml: RegularFileProperty

  @get:Input
  abstract val projectGroup: Property<String>

  @get:Input
  abstract val rootArtifactId: Property<String>

  @get:Input
  abstract val vcsUrl: Property<String>

  @get:Input
  abstract val licenseId: Property<String>

  @get:Input
  abstract val projectPathToArtifactId: MapProperty<String, String>

  @get:Input
  abstract val projectNameToArtifactId: MapProperty<String, String>

  @get:OutputFile
  abstract val normalizedJsonOutput: RegularFileProperty

  @get:OutputFile
  abstract val normalizedXmlOutput: RegularFileProperty

  @TaskAction
  fun normalize() {
    val group = projectGroup.get()
    val rootArtifact = rootArtifactId.get()
    val canonicalVcs = vcsUrl.get()
    val spdxLicense = licenseId.get()
    val byPath = projectPathToArtifactId.get()
    val byName = projectNameToArtifactId.get()

    normalizeJson(group, rootArtifact, canonicalVcs, spdxLicense, byPath, byName)
    normalizeXml(group, rootArtifact, canonicalVcs, spdxLicense, byPath, byName)
  }

  private fun extractProjectPath(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val queryStart = raw.indexOf('?')
    if (queryStart < 0) return null
    for (part in raw.substring(queryStart + 1).split('&')) {
      if (part.startsWith("project_path=")) {
        return URLDecoder.decode(part.removePrefix("project_path="), StandardCharsets.UTF_8)
      }
    }
    return null
  }

  private fun parseMavenPurl(raw: String?, group: String): Pair<String, String>? {
    if (raw.isNullOrBlank()) return null
    val prefix = "pkg:maven/$group/"
    if (!raw.startsWith(prefix)) return null
    val rest = raw.removePrefix(prefix).substringBefore('?')
    val at = rest.indexOf('@')
    if (at <= 0 || at >= rest.lastIndex) return null
    return rest.substring(0, at) to rest.substring(at + 1)
  }

  private fun resolveArtifactId(
    rawRefOrPurl: String?,
    currentName: String?,
    group: String,
    isRoot: Boolean,
    rootArtifact: String,
    byPath: Map<String, String>,
    byName: Map<String, String>,
  ): String {
    val projPath = extractProjectPath(rawRefOrPurl)
    if (projPath != null) {
      byPath[projPath]?.let { return it }
    }
    if (isRoot && rootArtifact.isNotBlank()) {
      return rootArtifact
    }
    if (!currentName.isNullOrBlank()) {
      byName[currentName]?.let { return it }
    }
    val purlName = parseMavenPurl(rawRefOrPurl, group)?.first
    if (purlName != null) {
      byName[purlName]?.let { return it }
      return purlName
    }
    return currentName.orEmpty()
  }

  private fun rewriteRef(
    raw: String,
    refRewrites: Map<String, String>,
    group: String,
    byPath: Map<String, String>,
    byName: Map<String, String>,
  ): String {
    refRewrites[raw]?.let { return it }
    val parsed = parseMavenPurl(raw, group) ?: return raw
    val (rawName, version) = parsed
    val needsRewrite = raw.contains("?project_path=") || rawName in byName
    if (!needsRewrite) return raw
    val artifactId = resolveArtifactId(raw, rawName, group, false, "", byPath, byName)
    return "pkg:maven/$group/$artifactId@$version"
  }

  private fun toMutableJson(value: Any?): Any? = when (value) {
    is Map<*, *> -> LinkedHashMap<String, Any?>().also { out ->
      for ((k, v) in value) {
        out[k.toString()] = toMutableJson(v)
      }
    }
    is List<*> -> ArrayList<Any?>(value.size).also { out ->
      for (item in value) {
        out.add(toMutableJson(item))
      }
    }
    else -> value
  }

  @Suppress("UNCHECKED_CAST")
  private fun normalizeJson(
    group: String,
    rootArtifact: String,
    canonicalVcs: String,
    spdxLicense: String,
    byPath: Map<String, String>,
    byName: Map<String, String>,
  ) {
    val parsed = JsonSlurper().parse(inputJson.get().asFile)
    val doc = toMutableJson(parsed) as MutableMap<String, Any?>
    val refRewrites = linkedMapOf<String, String>()

    fun normalizeComponent(comp: MutableMap<String, Any?>, isRoot: Boolean) {
      val compGroup = comp["group"]?.toString()?.trim()
      val currentName = comp["name"]?.toString()?.trim()
      if (isRoot || compGroup == group) {
        val oldPurl = comp["purl"]?.toString()
        val oldRef = comp["bom-ref"]?.toString()
        val version = comp["version"]?.toString().orEmpty()
          .ifBlank { parseMavenPurl(oldPurl ?: oldRef, group)?.second.orEmpty() }
        val artifactId = resolveArtifactId(oldPurl ?: oldRef, currentName, group, isRoot, rootArtifact, byPath, byName)
        val cleanPurl = "pkg:maven/$group/$artifactId@$version"
        if (!oldRef.isNullOrBlank()) refRewrites[oldRef] = cleanPurl
        if (!oldPurl.isNullOrBlank()) refRewrites[oldPurl] = cleanPurl
        comp["name"] = artifactId
        comp["purl"] = cleanPurl
        comp["bom-ref"] = cleanPurl
        comp["licenses"] = mutableListOf(linkedMapOf("license" to linkedMapOf("id" to spdxLicense)))
      } else if (!compGroup.isNullOrBlank() && !currentName.isNullOrBlank()) {
        UPSTREAM_LICENSE_OVERRIDES["$compGroup:$currentName"]?.let { overrideLicense ->
          comp["licenses"] = mutableListOf(linkedMapOf("license" to linkedMapOf("id" to overrideLicense)))
        }
      }
      if (isRoot) {
        val extRefs = (comp["externalReferences"] as? MutableList<Any?>)
          ?: mutableListOf<Any?>().also { comp["externalReferences"] = it }
        var updatedVcs = false
        for (item in extRefs) {
          val refMap = item as? MutableMap<String, Any?> ?: continue
          if (refMap["type"]?.toString() == "vcs") {
            refMap["url"] = canonicalVcs
            updatedVcs = true
          }
        }
        if (!updatedVcs) {
          extRefs.add(linkedMapOf("type" to "vcs", "url" to canonicalVcs))
        }
      }
    }

    val metadata = doc["metadata"] as? MutableMap<String, Any?>
    val rootComp = metadata?.get("component") as? MutableMap<String, Any?>
    if (rootComp != null) {
      normalizeComponent(rootComp, isRoot = true)
    }

    val components = doc["components"] as? MutableList<Any?>
    if (components != null) {
      for (item in components) {
        val comp = item as? MutableMap<String, Any?> ?: continue
        normalizeComponent(comp, isRoot = false)
      }
    }

    val deps = doc["dependencies"] as? MutableList<Any?>
    if (deps != null) {
      for (entry in deps) {
        val depMap = entry as? MutableMap<String, Any?> ?: continue
        val ref = depMap["ref"]?.toString()
        if (!ref.isNullOrBlank()) {
          depMap["ref"] = rewriteRef(ref, refRewrites, group, byPath, byName)
        }
        val dependsOn = depMap["dependsOn"] as? MutableList<Any?>
        if (dependsOn != null) {
          val rewritten = LinkedHashSet<String>()
          for (target in dependsOn) {
            val s = target?.toString() ?: continue
            rewritten.add(rewriteRef(s, refRewrites, group, byPath, byName))
          }
          depMap["dependsOn"] = rewritten.toMutableList()
        }
      }
    }

    val generator = JsonGenerator.Options().disableUnicodeEscaping().build()
    val pretty = JsonOutput.prettyPrint(generator.toJson(doc)) + "\n"
    normalizedJsonOutput.get().asFile.apply {
      parentFile.mkdirs()
      writeText(pretty, StandardCharsets.UTF_8)
    }
  }

  private fun directChild(parent: Element, localName: String): Element? {
    val children = parent.childNodes
    for (i in 0 until children.length) {
      val child = children.item(i) as? Element ?: continue
      if (child.localName == localName) return child
    }
    return null
  }

  private fun directChildren(parent: Element, localName: String): List<Element> {
    val result = mutableListOf<Element>()
    val children = parent.childNodes
    for (i in 0 until children.length) {
      val child = children.item(i) as? Element ?: continue
      if (child.localName == localName) result.add(child)
    }
    return result
  }

  private fun insertBeforeFirst(parent: Element, element: Element, beforeNames: Set<String>) {
    val children = parent.childNodes
    for (i in 0 until children.length) {
      val child = children.item(i) as? Element ?: continue
      if (child.localName in beforeNames) {
        parent.insertBefore(element, child)
        return
      }
    }
    parent.appendChild(element)
  }

  private fun setOrCreateChildText(
    doc: Document,
    ns: String?,
    parent: Element,
    localName: String,
    text: String,
    beforeNames: Set<String> = emptySet(),
  ) {
    val existing = directChild(parent, localName)
    if (existing != null) {
      existing.textContent = text
    } else {
      val created = doc.createElementNS(ns, localName).apply { textContent = text }
      insertBeforeFirst(parent, created, beforeNames)
    }
  }

  private fun setLicensesXml(doc: Document, ns: String?, comp: Element, spdxLicense: String) {
    val licenses = directChild(comp, "licenses") ?: doc.createElementNS(ns, "licenses").also {
      insertBeforeFirst(comp, it, setOf("purl", "modified", "externalReferences", "properties"))
    }
    while (licenses.firstChild != null) {
      licenses.removeChild(licenses.firstChild)
    }
    val licenseEl = doc.createElementNS(ns, "license")
    val idEl = doc.createElementNS(ns, "id").apply { textContent = spdxLicense }
    licenseEl.appendChild(idEl)
    licenses.appendChild(licenseEl)
  }

  private fun setVcsXml(doc: Document, ns: String?, comp: Element, canonicalVcs: String) {
    val extRefs = directChild(comp, "externalReferences") ?: doc.createElementNS(ns, "externalReferences").also {
      insertBeforeFirst(comp, it, setOf("properties"))
    }
    var updatedVcs = false
    for (refEl in directChildren(extRefs, "reference")) {
      if (refEl.getAttribute("type") == "vcs") {
        setOrCreateChildText(doc, ns, refEl, "url", canonicalVcs)
        updatedVcs = true
      }
    }
    if (!updatedVcs) {
      val refEl = doc.createElementNS(ns, "reference").apply { setAttribute("type", "vcs") }
      val urlEl = doc.createElementNS(ns, "url").apply { textContent = canonicalVcs }
      refEl.appendChild(urlEl)
      extRefs.appendChild(refEl)
    }
  }

  private fun stripBlankTextNodes(node: Node) {
    val children = node.childNodes
    for (i in children.length - 1 downTo 0) {
      val child = children.item(i)
      if (child.nodeType == Node.TEXT_NODE && child.textContent.isBlank()) {
        node.removeChild(child)
      } else if (child.nodeType == Node.ELEMENT_NODE) {
        stripBlankTextNodes(child)
      }
    }
  }

  private fun normalizeXml(
    group: String,
    rootArtifact: String,
    canonicalVcs: String,
    spdxLicense: String,
    byPath: Map<String, String>,
    byName: Map<String, String>,
  ) {
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    val doc = factory.newDocumentBuilder().parse(inputXml.get().asFile)
    val rootEl = doc.documentElement
    val ns = rootEl.namespaceURI
    val refRewrites = linkedMapOf<String, String>()

    fun normalizeComponent(comp: Element, isRoot: Boolean) {
      val compGroup = directChild(comp, "group")?.textContent?.trim()
      val currentName = directChild(comp, "name")?.textContent?.trim()
      if (isRoot || compGroup == group) {
        val oldPurl = directChild(comp, "purl")?.textContent?.trim()
        val oldRef = comp.getAttribute("bom-ref").takeIf { it.isNotBlank() }
        val version = directChild(comp, "version")?.textContent?.trim().orEmpty()
          .ifBlank { parseMavenPurl(oldPurl ?: oldRef, group)?.second.orEmpty() }
        val artifactId = resolveArtifactId(oldPurl ?: oldRef, currentName, group, isRoot, rootArtifact, byPath, byName)
        val cleanPurl = "pkg:maven/$group/$artifactId@$version"
        if (!oldRef.isNullOrBlank()) refRewrites[oldRef] = cleanPurl
        if (!oldPurl.isNullOrBlank()) refRewrites[oldPurl] = cleanPurl
        comp.setAttribute("bom-ref", cleanPurl)
        setOrCreateChildText(doc, ns, comp, "name", artifactId, setOf("version", "description", "hashes", "licenses", "purl"))
        setOrCreateChildText(doc, ns, comp, "purl", cleanPurl, setOf("modified", "externalReferences", "properties"))
        setLicensesXml(doc, ns, comp, spdxLicense)
      } else if (!compGroup.isNullOrBlank() && !currentName.isNullOrBlank()) {
        UPSTREAM_LICENSE_OVERRIDES["$compGroup:$currentName"]?.let { overrideLicense ->
          setLicensesXml(doc, ns, comp, overrideLicense)
        }
      }
      if (isRoot) {
        setVcsXml(doc, ns, comp, canonicalVcs)
      }
    }

    directChild(rootEl, "metadata")?.let { meta ->
      directChild(meta, "component")?.let { comp -> normalizeComponent(comp, isRoot = true) }
    }
    directChild(rootEl, "components")?.let { comps ->
      for (comp in directChildren(comps, "component")) {
        normalizeComponent(comp, isRoot = false)
      }
    }
    directChild(rootEl, "dependencies")?.let { depsEl ->
      for (depEl in directChildren(depsEl, "dependency")) {
        val ref = depEl.getAttribute("ref")
        if (ref.isNotBlank()) {
          depEl.setAttribute("ref", rewriteRef(ref, refRewrites, group, byPath, byName))
        }
        val seenNested = LinkedHashSet<String>()
        for (nested in directChildren(depEl, "dependency")) {
          val nestedRef = nested.getAttribute("ref")
          if (nestedRef.isBlank()) continue
          val rewritten = rewriteRef(nestedRef, refRewrites, group, byPath, byName)
          if (!seenNested.add(rewritten)) {
            depEl.removeChild(nested)
          } else {
            nested.setAttribute("ref", rewritten)
          }
        }
      }
    }

    stripBlankTextNodes(rootEl)
    val transformer = TransformerFactory.newInstance().newTransformer().apply {
      setOutputProperty(OutputKeys.ENCODING, "UTF-8")
      setOutputProperty(OutputKeys.INDENT, "yes")
      setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
    }
    val outFile = normalizedXmlOutput.get().asFile.apply { parentFile.mkdirs() }
    outFile.outputStream().use { stream ->
      transformer.transform(DOMSource(doc), StreamResult(stream))
    }
  }
}

/** Non-published platforms: the consumer BOM and the build-internal constraints platform. */
val platformProjects = setOf(":bom", ":build-platform")

/**
 * Line-coverage floors enforced by `jacocoTestCoverageVerification` (wired into `check`).
 * Ratcheted against the October remediation runs with modest headroom;
 * ratchet upwards as coverage improves. Every published JVM module with unit tests has an entry
 * in both `coverageFloors` and `branchCoverageFloors`.
 * Non-published modules (examples, benchmarks, :rdf:conformance, :rdf:examples) are not gated.
 */
val coverageFloors = mapOf(
  ":rdf:core" to "0.78", // measured 83.6% with serialization dispatch and round-trip contract tests
  ":rdf:holon" to "0.88", // measured 93.0% (2026-10-24)
  ":rdf:rdfb" to "0.80",
  ":rdf:jena" to "0.85",
  ":rdf:rdf4j" to "0.90",
  ":rdf:reasoning" to "0.87", // measured 90.1%
  ":rdf:reasoning-hermit" to "0.70", // measured 72.9%
  ":rdf:shacl-dsl" to "0.82", // measured 85.6%
  ":rdf:shacl-validation" to "0.85",
  ":rdf:sparql-lang" to "0.85", // measured 88.7% with DSL execution contract tests
  ":rdf:sparql" to "0.92", // measured 95.2%
  ":rdf:sparql-contract" to "0.80",
  ":rdf:testkit" to "0.85", // measured 91.0%
  ":rdf:jena-reasoning" to "0.80", // measured 94.7%
  ":rdf:rdf4j-reasoning" to "0.85", // measured 91.6%
  ":rdf:cli" to "0.83", // measured 86.5%
  ":kastor-gen:gradle-plugin" to "0.84", // measured 87.0%
  ":kastor-gen:processor" to "0.80",
  ":kastor-gen:runtime" to "0.78", // measured 84.0% after predicate-write and property-delegate contract tests
  ":kastor-gen:validation-jena" to "0.83",
  ":kastor-gen:validation-rdf4j" to "0.85",
  ":starters:jena-starter" to "0.85",
  ":starters:rdf4j-starter" to "0.85",
  ":starters:spring-boot-starter" to "0.85",
  ":tools:onto-quality" to "0.85",
  ":tools:onto-quality-metrics" to "0.80",
  // Offline download, resource-budget, and similarity tests measured 66.2%.
  // Native ONNX inference remains opt-in and is also exercised by the weekly lifecycle workflow.
  ":tools:onto-quality-embed" to "0.63",
  // Offline transport-contract, retry, parsing, and redaction tests measured 85.3%.
  // Live provider calls stay opt-in; the normal CI floor now protects the offline behavior.
  ":tools:onto-quality-llm-koog" to "0.80",
  ":tools:onto-quality-cli" to "0.80", // measured 84.8% after CLI extraction
)

// Branch coverage protects decisions that high line coverage can miss. Native-only paths have a separate gate.
val branchCoverageFloors = mapOf(
  ":rdf:core" to "0.72",
  ":rdf:holon" to "0.72", // measured 77.1% (2026-10-24)
  ":rdf:rdfb" to "0.68",
  ":rdf:jena" to "0.75",
  ":rdf:rdf4j" to "0.78",
  ":rdf:reasoning" to "0.80", // measured 83.1%
  ":rdf:reasoning-hermit" to "0.45", // measured 48.7%
  ":rdf:shacl-dsl" to "0.57", // measured 60.6%
  ":rdf:shacl-validation" to "0.72",
  ":rdf:sparql-lang" to "0.72", // measured 75.4%
  ":rdf:sparql" to "0.83", // measured 86.6%
  ":rdf:sparql-contract" to "0.61", // measured 64.3%
  ":rdf:testkit" to "0.64", // measured 67.9%
  ":rdf:jena-reasoning" to "0.68", // measured 71.1%
  ":rdf:rdf4j-reasoning" to "0.70", // measured 74.5%
  ":rdf:cli" to "0.70", // measured 73.3%
  ":kastor-gen:gradle-plugin" to "0.56", // measured 59.2%
  ":kastor-gen:processor" to "0.65",
  ":kastor-gen:runtime" to "0.68",
  ":kastor-gen:validation-jena" to "0.65", // measured 68.9%
  ":kastor-gen:validation-rdf4j" to "0.69", // measured 72.8%
  ":starters:jena-starter" to "0.60",
  ":starters:rdf4j-starter" to "0.60",
  ":starters:spring-boot-starter" to "0.70",
  ":tools:onto-quality" to "0.70",
  ":tools:onto-quality-metrics" to "0.65",
  ":tools:onto-quality-embed" to "0.51", // measured 54.4%
  ":tools:onto-quality-llm-koog" to "0.66", // measured 69.3%
  ":tools:onto-quality-cli" to "0.68", // measured 71.9%
)
check(branchCoverageFloors.keys == coverageFloors.keys) {
  val missingBranch = coverageFloors.keys - branchCoverageFloors.keys
  val extraBranch = branchCoverageFloors.keys - coverageFloors.keys
  "branchCoverageFloors keys must match coverageFloors keys (missing=$missingBranch, extra=$extraBranch)"
}

subprojects {
  dependencyLocking { lockAllConfigurations() }
  // Platform modules must not apply Kotlin/java-library.
  val isPlatform = project.path in platformProjects
  val isJvmModule = !isPlatform && buildFile.isFile

  val skipDependencyAnalysis =
    !isJvmModule ||
      project.path.startsWith(":benchmarks:") ||
      project.path.startsWith(":examples:")

  if (isJvmModule) {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "java-library")
    if (!skipDependencyAnalysis) {
      apply(plugin = "com.autonomousapps.dependency-analysis")
    }
  }

  // Apply KSP plugin only to example projects that run the processor on @Rdf sources.
  // None of the :kastor-gen:* library/plugin/validation modules generate code via KSP.
  if (project.path.startsWith(":examples:")) {
    apply(plugin = "com.google.devtools.ksp")
  }

  if (isJvmModule) {
    extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
      jvmToolchain(21)
    }
  }

  // Place each module's build under root build/modules/<path>
  layout.buildDirectory.set(
    rootProject.layout.buildDirectory.dir(
      "modules/" + project.path.removePrefix(":").replace(":", "/")
    )
  )

  // Repositories are declared only in settings.gradle.kts (FAIL_ON_PROJECT_REPOS).

  if (isJvmModule) {
    // Build-internal third-party platforms and security floors. Added at resolution time to
    // every resolvable configuration that sees a Kastor project (the same reach the former
    // BOM-borne floors had), and never to a declared/published scope, so consumers' POMs and
    // Gradle module metadata do not inherit them.
    val buildPlatformScope = configurations.dependencyScope("kastorBuildPlatform") {
      description = "Build-internal third-party platforms and security floors (never published)."
    }
    dependencies.add(buildPlatformScope.name, dependencies.platform(dependencies.project(mapOf("path" to ":build-platform"))))
    afterEvaluate {
      configurations.configureEach {
        if (isCanBeResolved && name != "sbomRuntimeClasspath" && hierarchy.any { c -> c.dependencies.any { it is ProjectDependency } }) {
          extendsFrom(buildPlatformScope.get())
        }
      }
    }

    dependencies {
      add("api", platform(project(":bom")))
      add("testImplementation", rootProject.libs.kotlin.test)
      add("testImplementation", rootProject.libs.junit.api)
      add("testRuntimeOnly", rootProject.libs.junit.engine)
      add("testRuntimeOnly", rootProject.libs.junit.platform.launcher)

      // Add KSP processor dependency for example projects that run codegen.
      // Exclude simple hello-world and hello-codegen examples (they can enable KSP manually if needed).
      if (project.path.startsWith(":examples:") && project.path != ":examples:hello-world" && project.path != ":examples:hello-codegen") {
        add("ksp", project(":kastor-gen:processor"))
      }
    }

    val testMaxHeap = providers.gradleProperty("kastor.test.maxHeap").orElse("1g")
    val testMaxForks = providers.gradleProperty("kastor.test.maxParallelForks").map(String::toInt).orElse(1)
    // Per-test and per-task ceilings; raise them per machine with -Pkastor.test.timeout=10m (JUnit duration syntax)
    // or -Pkastor.test.taskTimeoutMinutes=90.
    val testTimeout = providers.gradleProperty("kastor.test.timeout").orElse("5m")
    val testTaskTimeoutMinutes = providers.gradleProperty("kastor.test.taskTimeoutMinutes").map(String::toLong).orElse(60L)
    tasks.withType(org.gradle.api.tasks.testing.Test::class.java).configureEach {
      useJUnitPlatform()
      // Bound every test JVM. The JVM default (25% of physical RAM) multiplied by concurrent
      // forks and daemons exhausted memory on developer machines. Override per machine in
      // ~/.gradle/gradle.properties: kastor.test.maxHeap=2g, kastor.test.maxParallelForks=2.
      maxHeapSize = testMaxHeap.get()
      maxParallelForks = testMaxForks.get()
      // A hung test must fail, not stall the run until the CI job timeout. JUnit interrupts any test or lifecycle
      // method that runs longer than the default (the slowest offline test takes about 35 s; Gradle TestKit
      // suites declare their own @Timeout). A deadlock that ignores interruption is stopped by the task timeout,
      // and with `--continue` every other module's results are still reported.
      systemProperty("junit.jupiter.execution.timeout.default", testTimeout.get())
      timeout.set(java.time.Duration.ofMinutes(testTaskTimeoutMinutes.get()))
      // Persistent-store tests can retain mapped files until the worker JVM exits.
      // Keep scratch files on the build volume and clean after successful worker exit.
      val scratch = layout.buildDirectory.dir("test-tmp/$name").get().asFile
      val buildRoot = rootProject.layout.buildDirectory.get().asFile
      val clearScratch = {
        val path = scratch.canonicalFile.toPath()
        val allowed = buildRoot.canonicalFile.toPath()
        check(path.startsWith(allowed) && path != allowed) { "Unsafe test scratch directory: $path" }
        if (Files.exists(path)) {
          // No FOLLOW_LINKS: links inside a fixture are deleted, never traversed.
          Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
          }
        }
      }
      systemProperty("java.io.tmpdir", scratch.absolutePath)
      doFirst { clearScratch(); check(scratch.mkdirs() || scratch.isDirectory) }
      doLast { clearScratch() }
      // Opt-in selection is part of test identity; changing these flags must not
      // reuse a report in which the requested native/remote tests were skipped.
      listOf("KASTOR_SKIP_EMBEDDING_TESTS", "KASTOR_SKIP_OPENAI_LLM_TESTS",
        "KASTOR_RUN_EMBEDDING_TESTS", "KASTOR_RUN_OPENAI_LLM_TESTS", "KASTOR_RUN_SOAK_TESTS", "KASTOR_SOAK_CYCLES",
        "KASTOR_OOPS_BENCHMARK").forEach { name ->
        inputs.property(name, providers.environmentVariable(name).orElse(""))
      }
    }
    apply(plugin = "jacoco")
    extensions.configure<org.gradle.testing.jacoco.plugins.JacocoPluginExtension> {
      toolVersion = "0.8.15"
    }
    tasks.withType<org.gradle.testing.jacoco.tasks.JacocoReport>().configureEach {
      reports { xml.required.set(true); html.required.set(true) }
    }
    coverageFloors[project.path]?.let { floor ->
      val verification = tasks.named<org.gradle.testing.jacoco.tasks.JacocoCoverageVerification>("jacocoTestCoverageVerification") {
        violationRules {
          rule {
            limit {
              counter = "LINE"
              value = "COVEREDRATIO"
              minimum = floor.toBigDecimal()
            }
            branchCoverageFloors[project.path]?.let { branchFloor ->
              limit { counter = "BRANCH"; value = "COVEREDRATIO"; minimum = branchFloor.toBigDecimal() }
            }
          }
        }
      }
      tasks.named("check") { dependsOn(verification) }
    }
    val automaticModuleName = "com.geoknoesis.kastor." +
      project.path.removePrefix(":").removePrefix("kastor-").replace(":", ".").replace("-", ".")
    val rootLicense = rootProject.file("LICENSE")
    val rootNotice = rootProject.file("NOTICE")
    tasks.withType<org.gradle.jvm.tasks.Jar>().configureEach {
      manifest.attributes["Implementation-Version"] = project.version.toString()
      manifest.attributes["Automatic-Module-Name"] = automaticModuleName
      isPreserveFileTimestamps = false
      isReproducibleFileOrder = true
      from(listOf(rootLicense, rootNotice)) {
        into("META-INF")
        duplicatesStrategy = org.gradle.api.file.DuplicatesStrategy.EXCLUDE
      }
    }

    // Prevent LGPL-carrying dependencies (HermiT / Trove4j / GNU Getopt / OWL API) from leaking
    // onto the compile or runtime classpaths of any Apache-2.0 module, plugin, or downstream consumer.
    if (project.path != ":rdf:reasoning-hermit") {
      val forbiddenLgplCoordinates = listOf(
        ":rdf:reasoning-hermit",
        "com.geoknoesis.kastor:rdf-reasoning-hermit",
        "net.sourceforge.owlapi:org.semanticweb.hermit",
        "net.sourceforge.owlapi:owlapi-",
        "net.sf.trove4j:trove4j",
        "gnu.getopt:java-getopt",
      )
      val projectPath = project.path
      val compileIds = configurations.named("compileClasspath").map { cfg ->
        cfg.incoming.resolutionResult.allComponents.map { it.id.displayName }.sorted()
      }
      val runtimeIds = configurations.named("runtimeClasspath").map { cfg ->
        cfg.incoming.resolutionResult.allComponents.map { it.id.displayName }.sorted()
      }
      val checkNoLgplPropagation = tasks.register("checkNoLgplPropagation") {
        group = "verification"
        description = "Fails if LGPL-carrying dependencies (e.g. HermiT, Trove4j, GNU Getopt) appear on compile/runtime classpaths."
        inputs.property("compileIds", compileIds)
        inputs.property("runtimeIds", runtimeIds)
        val stamp = layout.buildDirectory.file("verification/no-lgpl-propagation.ok")
        outputs.file(stamp)
        doLast {
          val violations = buildList {
            for ((scope, ids) in listOf("compileClasspath" to compileIds.get(), "runtimeClasspath" to runtimeIds.get())) {
              for (id in ids) {
                if (forbiddenLgplCoordinates.any { forbidden -> id.contains(forbidden) }) {
                  add("$scope -> $id")
                }
              }
            }
          }
          check(violations.isEmpty()) {
            "LGPL propagation detected in $projectPath:\n" + violations.joinToString("\n") { "  - $it" }
          }
          stamp.get().asFile.apply { parentFile.mkdirs(); writeText("ok\n") }
        }
      }
      tasks.named("check") { dependsOn(checkNoLgplPropagation) }
    }

    // Sources JAR
    tasks.register<org.gradle.api.tasks.bundling.Jar>("sourcesJar") {
      archiveClassifier.set("sources")
      val sourceSets = project.extensions.getByType(org.gradle.api.tasks.SourceSetContainer::class.java)
      from(sourceSets.getByName("main").allSource)
    }

    // Javadoc JAR (may be empty for pure Kotlin projects)
    tasks.register<org.gradle.api.tasks.bundling.Jar>("javadocJar") {
      archiveClassifier.set("javadoc")
      val javadoc = tasks.findByName("javadoc") as? org.gradle.api.tasks.javadoc.Javadoc
      if (javadoc != null) {
        dependsOn(javadoc)
        from(javadoc.destinationDir)
      }
    }
  }

  // Resolves every resolvable configuration so `--write-locks` refreshes complete lock state:
  //   ./gradlew resolveAndLockAll --write-locks
  tasks.register("resolveAndLockAll") {
    group = "help"
    description = "Resolves all resolvable configurations (use with --write-locks)."
    notCompatibleWithConfigurationCache("Resolves configurations at execution time")
    doLast {
      configurations.filter { it.isCanBeResolved }.forEach { it.resolve() }
    }
  }

  pluginManager.withPlugin("maven-publish") {
    if (isJvmModule) {
      apply(plugin = "org.jetbrains.dokka")
      val relativeProjectPath = project.projectDir.relativeTo(rootProject.projectDir).invariantSeparatorsPath
      extensions.configure<org.jetbrains.dokka.gradle.DokkaExtension> {
        moduleName.set(publishedProjectArtifactIds.getting(project.path).orElse(project.name))
        dokkaPublications.configureEach {
          failOnWarning.set(true)
        }
        dokkaSourceSets.configureEach {
          perPackageOption {
            matchingRegex.set(""".*\.internal(\..*)?""")
            suppress.set(true)
          }
          sourceLink {
            localDirectory.set(project.layout.projectDirectory.dir("src"))
            remoteUrl("https://github.com/geoknoesis/kastor/blob/main/$relativeProjectPath/src")
            remoteLineSuffix.set("#L")
          }
        }
      }
      rootProject.dependencies.add("dokka", rootProject.project(project.path))
      extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
        @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
        abiValidation { }
      }
      tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin") {
        compilerOptions {
          allWarningsAsErrors.set(true)
        }
      }
      tasks.named<org.gradle.api.tasks.bundling.Jar>("javadocJar") {
        dependsOn("dokkaGeneratePublicationHtml")
        from(layout.buildDirectory.dir("dokka/html"))
      }
      // CycloneDX SBOM of the published runtime closure, attached to the module's publication as
      // <artifactId>-<version>-cyclonedx.{json,xml}. scripts/check-staged-publications.py requires both.
      // Resolved via a locked dedicated configuration that excludes build-internal :build-platform so internal
      // alignment BOMs (Netty, OpenTelemetry, etc.) never pollute published SBOMs.
      val sbomRuntimeClasspath = configurations.resolvable("sbomRuntimeClasspath") {
        description = "Published runtime dependency closure for CycloneDX SBOM generation (excludes :build-platform)."
        attributes {
          attribute(org.gradle.api.attributes.Usage.USAGE_ATTRIBUTE, objects.named(org.gradle.api.attributes.Usage.JAVA_RUNTIME))
          attribute(org.gradle.api.attributes.Category.CATEGORY_ATTRIBUTE, objects.named(org.gradle.api.attributes.Category.LIBRARY))
          attribute(org.gradle.api.attributes.Bundling.BUNDLING_ATTRIBUTE, objects.named(org.gradle.api.attributes.Bundling.EXTERNAL))
          attribute(org.gradle.api.attributes.LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(org.gradle.api.attributes.LibraryElements.JAR))
          attribute(org.gradle.api.attributes.java.TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(org.gradle.api.attributes.java.TargetJvmEnvironment.STANDARD_JVM))
        }
        extendsFrom(
          configurations.getByName("api"),
          configurations.getByName("implementation"),
          configurations.getByName("runtimeOnly"),
        )
      }
      apply(plugin = "org.cyclonedx.bom")
      val sbom = tasks.named<org.cyclonedx.gradle.CyclonedxDirectTask>("cyclonedxDirectBom") {
        includeConfigs.set(listOf(sbomRuntimeClasspath.name))
      }
      val isPluginMarker = { publication: MavenPublication -> publication.name.endsWith("PluginMarkerMaven") }
      // Name the SBOM's root component after the published coordinates, not the Gradle project name.
      // Lazy: java-gradle-plugin creates its publication (and modules rename artifactIds) after this runs.
      val mainPublication = provider {
        extensions.getByType<PublishingExtension>().publications.withType<MavenPublication>()
          .first { !isPluginMarker(it) }
      }
      sbom.configure {
        componentGroup.set(mainPublication.map { it.groupId })
        componentName.set(mainPublication.map { it.artifactId })
        componentVersion.set(mainPublication.map { it.version })
      }
      val normalizedSbom = tasks.register<NormalizeCycloneDxSbomTask>("normalizeCycloneDxSbom") {
        group = "publishing"
        description = "Normalizes CycloneDX JSON and XML SBOM metadata, VCS URL, licenses, and internal Kastor coordinates."
        inputJson.set(sbom.flatMap { it.jsonOutput })
        inputXml.set(sbom.flatMap { it.xmlOutput })
        normalizedJsonOutput.set(layout.buildDirectory.file("reports/cyclonedx-normalized/bom.json"))
        normalizedXmlOutput.set(layout.buildDirectory.file("reports/cyclonedx-normalized/bom.xml"))
        projectGroup.set(project.group.toString())
        rootArtifactId.set(publishedProjectArtifactIds.getting(project.path).orElse(project.name))
        vcsUrl.set("https://github.com/geoknoesis/kastor")
        licenseId.set("Apache-2.0")
        projectPathToArtifactId.set(publishedProjectArtifactIds)
        projectNameToArtifactId.set(publishedProjectNameToArtifactId)
      }
      extensions.configure<PublishingExtension> {
        publications.withType<MavenPublication>().matching { !isPluginMarker(it) }.configureEach {
          artifact(normalizedSbom.flatMap { it.normalizedJsonOutput }) { classifier = "cyclonedx"; extension = "json"; builtBy(normalizedSbom) }
          artifact(normalizedSbom.flatMap { it.normalizedXmlOutput }) { classifier = "cyclonedx"; extension = "xml"; builtBy(normalizedSbom) }
        }
      }

      // Hard release guard: a non-SNAPSHOT publication must never depend on any -SNAPSHOT dependency.
      val projectPath = project.path
      val projectVersionStr = project.version.toString()
      val compileModuleVersions = configurations.named("compileClasspath").map { cfg ->
        val rootId = cfg.incoming.resolutionResult.root.id
        cfg.incoming.resolutionResult.allComponents
          .filter { it.id != rootId }
          .mapNotNull { component ->
            val mv = component.moduleVersion ?: return@mapNotNull null
            "${mv.group}:${mv.name}:${mv.version}"
          }
          .distinct()
          .sorted()
      }
      val runtimeModuleVersions = configurations.named("runtimeClasspath").map { cfg ->
        val rootId = cfg.incoming.resolutionResult.root.id
        cfg.incoming.resolutionResult.allComponents
          .filter { it.id != rootId }
          .mapNotNull { component ->
            val mv = component.moduleVersion ?: return@mapNotNull null
            "${mv.group}:${mv.name}:${mv.version}"
          }
          .distinct()
          .sorted()
      }
      val checkNoSnapshotDependencies = tasks.register("checkNoSnapshotDependencies") {
        group = "verification"
        description = "Fails if a non-SNAPSHOT release resolves any -SNAPSHOT compile or runtime dependency."
        inputs.property("projectVersion", projectVersionStr)
        inputs.property("compileModuleVersions", compileModuleVersions)
        inputs.property("runtimeModuleVersions", runtimeModuleVersions)
        val stamp = layout.buildDirectory.file("verification/no-snapshot-dependencies.ok")
        outputs.file(stamp)
        doLast {
          if (!projectVersionStr.endsWith("-SNAPSHOT")) {
            val violations = buildList {
              for ((scope, coords) in listOf(
                "compileClasspath" to compileModuleVersions.get(),
                "runtimeClasspath" to runtimeModuleVersions.get(),
              )) {
                for (coord in coords) {
                  if (coord.substringAfterLast(":").endsWith("-SNAPSHOT")) {
                    add("$scope -> $coord")
                  }
                }
              }
            }
            check(violations.isEmpty()) {
              "Non-SNAPSHOT release $projectPath ($projectVersionStr) cannot depend on -SNAPSHOT dependencies:\n" +
                violations.joinToString("\n") { "  - $it" }
            }
          }
          stamp.get().asFile.apply { parentFile.mkdirs(); writeText("ok\n") }
        }
      }
      tasks.withType<PublishToMavenRepository>().configureEach {
        dependsOn(checkNoSnapshotDependencies)
      }
    }
    extensions.configure<PublishingExtension> {
      repositories { maven { name = "staging"; url = rootProject.layout.buildDirectory.dir("release-repository").get().asFile.toURI() } }
      publications.withType<MavenPublication>().configureEach {
        if (project.path == ":kastor-gen:gradle-plugin" && name == "pluginMaven" && !pluginManager.hasPlugin("com.gradle.plugin-publish")) {
          artifact(tasks.named("sourcesJar")); artifact(tasks.named("javadocJar"))
        }
        pom {
          name.convention(provider { artifactId })
          url.set("https://github.com/geoknoesis/kastor")
          if (project.path == ":rdf:reasoning-hermit") {
            description.set(
              "Optional Kastor OWL DL reasoner adapter for HermiT. Adapter source is Apache-2.0; " +
                "runtime dependencies carry LGPL-3.0 (HermiT), LGPL-2.1(+) (GNU Trove, GNU Getopt), " +
                "and dual LGPL-3.0/Apache-2.0 (OWL API). Excluded from kastor-bom."
            )
            licenses {
              license {
                name.set("Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                comments.set(
                  "Kastor adapter source is Apache-2.0; optional runtime dependencies carry LGPL-3.0 (HermiT) " +
                    "and LGPL-2.1(+) (Trove4j, GNU Getopt). See NOTICE."
                )
              }
            }
          } else {
            val moduleDescriptions = mapOf(
              ":bom" to "Kastor Bill of Materials (BOM) aligning all core Apache-2.0 Kastor RDF and Kastor Gen runtime artifacts.",
              ":rdf:core" to "Kastor RDF Core API: provider-agnostic RDF 1.2 terms, graphs, datasets, repositories, DSLs, Java 21 facade, and standard vocabularies.",
              ":rdf:sparql-contract" to "Internal SPARQL security sandbox and RE2/J pattern contract shared by Kastor RDF providers.",
              ":rdf:sparql-lang" to "Pure-Kotlin SPARQL 1.1/1.2 parser, AST, renderer, and type-safe query/update DSL.",
              ":rdf:shacl-dsl" to "Type-safe Kotlin DSL for authoring W3C SHACL 1.2 shapes graphs.",
              ":rdf:shacl-validation" to "Native W3C SHACL 1.2 validation engine backed by linear-time RE2/J regex evaluation and validation report serialization.",
              ":rdf:jena" to "Apache Jena backend provider for Kastor RDF (in-memory, RDFS inference, TDB2 persistence, and RIOT parsing/serialization).",
              ":rdf:jena-reasoning" to "Apache Jena RDFS and OWL rule reasoning provider for Kastor RDF.",
              ":rdf:rdf4j" to "Eclipse RDF4J backend provider for Kastor RDF (MemoryStore, NativeStore, RDFS inference, ShaclSail, and Rio parsing/serialization).",
              ":rdf:rdf4j-reasoning" to "Eclipse RDF4J RDFS reasoning provider for Kastor RDF.",
              ":rdf:sparql" to "Hardened HTTP SPARQL 1.1/1.2 endpoint provider for Kastor RDF with DNS pinning, bounded responses, and SPARQL 1.2 JSON decoding.",
              ":rdf:reasoning" to "Provider-agnostic RDF/OWL reasoning API and ServiceLoader registry for Kastor RDF.",
              ":rdf:testkit" to "JUnit testing utilities, graph isomorphism assertions, and provider contract suites for Kastor RDF.",
              ":rdf:cli" to "Command-line utility (kastor-rdf) for parsing, converting, inspecting, and diffing RDF 1.2 documents.",
              ":rdf:holon" to "Verifiable SHACL-validated RDF Holon graph packages with bundled W3C SHACL-for-SHACL validation.",
              ":rdf:rdfb" to "Pure-Kotlin RDF-B compact binary RDF 1.2 serialization and indexed triple store.",
              ":kastor-gen:runtime" to "Kastor Gen runtime library for RDF-backed domain interfaces, wrappers, materialization, and SHACL validation hooks.",
              ":kastor-gen:processor" to "Kastor Gen KSP symbol processor generating type-safe Kotlin interfaces, wrappers, data classes, and instance DSLs from SHACL and annotations.",
              ":kastor-gen:gradle-plugin" to "Kastor Gen Gradle plugin generating domain models, wrappers, vocabularies, and DSLs from SHACL shapes and JSON-LD contexts.",
              ":kastor-gen:validation-jena" to "Apache Jena SHACL validation adapter for Kastor Gen domain wrappers.",
              ":kastor-gen:validation-rdf4j" to "Eclipse RDF4J SHACL validation adapter for Kastor Gen domain wrappers.",
              ":starters:jena-starter" to "One-dependency Kastor RDF starter bundling Core, Apache Jena (memory/RDFS/TDB2), hardened SPARQL HTTP endpoints, and native SHACL 1.2 validation.",
              ":starters:rdf4j-starter" to "One-dependency Kastor RDF starter bundling Core, Eclipse RDF4J (memory/RDFS/native), hardened SPARQL HTTP endpoints, and native SHACL 1.2 validation.",
              ":starters:spring-boot-starter" to "Spring Boot 3 auto-configuration starter for Kastor RDF repositories (`kastor.*` properties, lifecycle shutdown, and optional Actuator health indicator).",
              ":tools:onto-quality" to "Experimental Kastor ontology quality checker evaluating OWL/SKOS/RDF ontologies against curated SHACL pitfall catalogs.",
              ":tools:onto-quality-metrics" to "Experimental OQuaRE and structural vocabulary metrics calculator for OWL/SKOS ontologies.",
              ":tools:onto-quality-embed" to "Experimental local ONNX MiniLM embedding and semantic similarity enrichment for ontology quality checks.",
              ":tools:onto-quality-llm-koog" to "Experimental Koog LLM-powered finding explanation enricher for Kastor ontology quality reports.",
              ":tools:onto-quality-cli" to "Experimental onto-qa command-line tool for auditing OWL/SKOS ontologies in local workflows and CI pipelines.",
            )
            description.convention(moduleDescriptions[project.path] ?: "Kastor module ${project.path}")
            licenses { license { name.set("Apache License, Version 2.0"); url.set("https://www.apache.org/licenses/LICENSE-2.0.txt") } }
          }
          scm {
            url.set("https://github.com/geoknoesis/kastor")
            connection.set("scm:git:https://github.com/geoknoesis/kastor.git")
            developerConnection.set("scm:git:ssh://git@github.com/geoknoesis/kastor.git")
          }
          issueManagement { system.set("GitHub Issues"); url.set("https://github.com/geoknoesis/kastor/issues") }
          developers { developer { id.set("geoknoesis"); name.set("Geoknoesis"); url.set("https://github.com/geoknoesis") } }
        }
      }
    }
    tasks.withType<PublishToMavenRepository>().configureEach { mustRunAfter(":cleanReleaseRepository") }
    // Signing is optional for local staging, but mandatory for :centralBundle (enforced below).
    // Blank values count as absent: GitHub Actions expands a missing secret to "".
    val signingKey = providers.environmentVariable("KASTOR_SIGNING_KEY").filter { it.isNotBlank() }
    if (signingKey.isPresent) {
      apply(plugin = "signing")
      extensions.configure<SigningExtension> {
        useInMemoryPgpKeys(signingKey.get(), providers.environmentVariable("KASTOR_SIGNING_PASSWORD").orNull)
        sign(extensions.getByType<PublishingExtension>().publications)
      }
    }
  }
}

// ---------------------------------------------------------------------------------------------
// Release publication
//
//   publishAllPublicationsToStagingRepository  -> build/release-repository (unsigned allowed)
//   centralBundle                              -> signed Maven Central Portal bundle zip (local use)
//
// .github/workflows/publish.yml does not run centralBundle: it signs and bundles the exact
// build/release-repository that release-readiness.yml staged and tested in the same workflow run,
// so the uploaded bytes are the tested bytes. Nothing in this build uploads anywhere.
// ---------------------------------------------------------------------------------------------
val releaseRepository = layout.buildDirectory.dir("release-repository")

val cleanReleaseRepository = tasks.register<Delete>("cleanReleaseRepository") {
  group = "publishing"
  description = "Deletes build/release-repository so bundles never contain stale versions."
  delete(releaseRepository)
}

val publishingProjects = provider { subprojects.filter { it.plugins.hasPlugin("maven-publish") } }

val centralBundle = tasks.register<Zip>("centralBundle") {
  group = "publishing"
  description = "Builds a signed Maven Central Portal bundle from the staging repository (release versions only)."
  dependsOn(cleanReleaseRepository)
  dependsOn(publishingProjects.map { projects -> projects.map { "${it.path}:publishAllPublicationsToStagingRepository" } })
  from(releaseRepository) { exclude("**/maven-metadata*") }
  archiveFileName.set(provider { "kastor-${project.version}-central-bundle.zip" })
  destinationDirectory.set(layout.buildDirectory.dir("central"))
  isPreserveFileTimestamps = false
  isReproducibleFileOrder = true
}

gradle.taskGraph.whenReady {
  if (hasTask(centralBundle.get())) {
    val releaseVersion = project.version.toString()
    check(!releaseVersion.endsWith("-SNAPSHOT") && releaseVersion != "unspecified") {
      "centralBundle publishes release versions only (current version: $releaseVersion). " +
        "Set version=X.Y.Z in gradle.properties in the release commit and tag it vX.Y.Z."
    }
    check(providers.environmentVariable("KASTOR_SIGNING_KEY").filter { it.isNotBlank() }.isPresent) {
      "Release publication must be signed: set KASTOR_SIGNING_KEY (ASCII-armored private key) " +
        "and KASTOR_SIGNING_PASSWORD. Unsigned artifacts are only allowed in the local staging repository."
    }
  }
}

// Collect only current task outputs, retaining module paths to avoid filename collisions.
val collectArtifacts = tasks.register<org.gradle.api.tasks.Sync>("collectArtifacts") {
  duplicatesStrategy = org.gradle.api.file.DuplicatesStrategy.FAIL
  subprojects.filter { it.buildFile.isFile }.forEach { p ->
    dependsOn("${p.path}:assemble")
    if (p.path !in platformProjects) {
      listOf("jar", "sourcesJar", "javadocJar").forEach { taskName ->
        from(p.tasks.named<org.gradle.jvm.tasks.Jar>(taskName).flatMap { it.archiveFile }) {
          into(p.path.removePrefix(":").replace(":", "/"))
        }
      }
    }
  }
  into(layout.buildDirectory.dir("artifacts"))
}

// Root aggregate build task
(if ("build" in tasks.names) tasks.named("build") else tasks.register("build")).configure {
  dependsOn(collectArtifacts)
  dependsOn("check")
  dependsOn(subprojects.filter { it.buildFile.isFile }.map { "${it.path}:check" })
  dependsOn("conformanceSmokeTest")
}

// Hello World example task
tasks.register("helloWorld") {
  group = "examples"
  description = "Run the hello-world example"
  dependsOn(":examples:hello-world:run")
}

// Hello Codegen example task
tasks.register("helloCodegen") {
  group = "examples"
  description = "Run the hello-codegen example"
  dependsOn(":examples:hello-codegen:run")
}

tasks.register("conformanceSmokeTest") {
  group = "verification"
  description =
    "Runs :rdf:conformance RDF 1.2 harness smoke tests (bundled fixture; no W3C corpus download)."
  dependsOn(":rdf:conformance:conformanceSmokeTest")
}
