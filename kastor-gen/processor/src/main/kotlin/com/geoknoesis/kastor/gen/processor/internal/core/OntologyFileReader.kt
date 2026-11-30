// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.core

import com.geoknoesis.kastor.gen.processor.api.exceptions.FileNotFoundException
import com.geoknoesis.kastor.gen.processor.api.model.ErrorContext
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyClass
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.parsers.JsonLdContextParser
import com.geoknoesis.kastor.gen.processor.internal.parsers.OntologyExtractor
import com.geoknoesis.kastor.gen.processor.internal.parsers.ShaclParser
import com.geoknoesis.kastor.gen.processor.internal.utils.VocabularyMapper
import com.google.devtools.ksp.processing.KSPLogger
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Reads and parses ontology files (SHACL, JSON-LD context, OWL/RDFS).
 *
 * A relative path such as `@Rdf(shacl = "shapes.ttl")` is resolved, in order, against:
 * 1. the resource directories of the source set containing the annotated file
 *    (`src/<set>/kotlin/…/File.kt` → `src/<set>/resources`, then `src/main/resources`, then the project directory),
 * 2. [searchRoots] (the KSP option `kastor.gen.resources`, a path-separator separated list),
 * 3. the processor class path (legacy behaviour).
 *
 * Relative paths are confined to their allowed roots (via normalized and canonical `toRealPath()` checks so `..` and
 * symlinks cannot escape). Absolute paths are rejected unless [allowAbsolutePaths] is `true`
 * (`kastor.gen.allowAbsolutePaths=true`).
 *
 * Problems are thrown, never logged, so that the processor reports each one once, at the annotated symbol: a missing
 * file as [FileNotFoundException] (its cause lists the locations tried), an unreadable one as an [java.io.IOException]
 * and a file that does not parse as an [IllegalArgumentException].
 *
 * @param searchRoots additional directories to resolve relative ontology paths against
 * @param allowAbsolutePaths whether absolute paths in ontology annotations are permitted (default false)
 */
public class OntologyFileReader(
    private val logger: KSPLogger,
    private val searchRoots: List<File> = emptyList(),
    private val allowAbsolutePaths: Boolean = false,
) {

    /** Files (not class-path resources) read so far; KSP cannot track them, so the processor reports them. */
    internal val resolvedFiles: MutableSet<File> = LinkedHashSet()

    private val shaclParser = ShaclParser(logger)
    private val contextParser = JsonLdContextParser(logger)
    private val ontologyExtractor = OntologyExtractor(logger)

    /**
     * Loads ontology model from SHACL and context files.
     *
     * @param near the annotated source file, used to locate its source set's resources
     */
    public fun loadOntologyModel(shaclPath: String, contextPath: String? = null, near: File? = null): OntologyModel {
        logger.info("Processing SHACL file: $shaclPath")

        val shapes = open(shaclPath, near).use { shaclParser.parseShacl(it) }
        logger.info("Parsed ${shapes.size} SHACL shapes")

        val context = if (contextPath != null && contextPath.isNotEmpty()) {
            logger.info("Processing context file: $contextPath")
            val parsedContext = open(contextPath, near).use { contextParser.parseContext(it) }
            logger.info("Parsed context with ${parsedContext.prefixes.size} prefixes and ${parsedContext.propertyMappings.size} properties")
            parsedContext
        } else {
            logger.info("No context file provided, using empty context")
            createEmptyContext()
        }

        return OntologyModel(shapes, context)
    }

    /**
     * Loads ontology classes from OWL/RDFS file.
     */
    public fun loadOntologyClasses(ontologyPath: String?, near: File? = null): List<OntologyClass> {
        if (ontologyPath == null || ontologyPath.isEmpty()) {
            return emptyList()
        }

        val classes = open(ontologyPath, near).use { ontologyExtractor.extractClasses(it) }
        logger.info("Parsed ${classes.size} ontology classes")

        return classes
    }

    /** Candidate files for [path], in resolution order. */
    public fun candidates(path: String, near: File? = null): List<File> {
        val requestedFile = File(path)
        val requestedPath = parsePath(path)
        if (isAbsoluteOrRooted(path, requestedFile, requestedPath)) {
            require(allowAbsolutePaths) {
                "Absolute ontology path '$path' is not allowed; use a path relative to configured resource roots " +
                    "or set KSP option ${OntologyProcessor.ALLOW_ABSOLUTE_PATHS_OPTION}=true."
            }
            return listOf(requestedFile)
        }
        val normalizedRelative = requestedPath.normalize()
        require(normalizedRelative.nameCount == 0 || normalizedRelative.getName(0).toString() != "..") {
            "Ontology path '$path' escapes allowed resource roots."
        }
        return allowedRoots(near).map { root -> resolveContained(root, normalizedRelative, path) }
    }

    private fun allowedRoots(near: File?): List<File> {
        val dirs = LinkedHashSet<File>()
        near?.absoluteFile?.let { source ->
            var dir: File? = source.parentFile
            var below: File? = null
            while (dir != null) {
                val parent = dir.parentFile
                // The nearest src/<sourceSet>/<language> layout: a package directory that happens to be called `src`
                // is not followed by a language directory, so it is not mistaken for the source root.
                if (parent != null && parent.name == "src" && below?.name in SOURCE_LANGUAGE_DIRS) {
                    dirs += File(dir, "resources")
                    dirs += File(parent, "main/resources")
                    parent.parentFile?.let { dirs += it }
                    break
                }
                below = dir
                dir = parent
            }
        }
        dirs += searchRoots
        return dirs.toList()
    }

    private fun parsePath(path: String): Path = try {
        Paths.get(path)
    } catch (e: InvalidPathException) {
        throw IllegalArgumentException("Invalid ontology path '$path': ${e.message}", e)
    }

    private fun isAbsoluteOrRooted(path: String, file: File, nioPath: Path): Boolean =
        file.isAbsolute ||
            nioPath.isAbsolute ||
            nioPath.root != null ||
            path.startsWith("/") ||
            path.startsWith("\\") ||
            (path.length >= 2 && path[0].isLetter() && path[1] == ':')

    private fun resolveContained(root: File, normalizedRelative: Path, rawPath: String): File {
        val normalizedRoot = root.toPath().toAbsolutePath().normalize()
        val resolved = normalizedRoot.resolve(normalizedRelative).normalize()
        require(resolved.startsWith(normalizedRoot)) {
            "Ontology path '$rawPath' escapes allowed root '${root.path}'."
        }
        if (Files.exists(normalizedRoot) && Files.exists(resolved)) {
            val realRoot = normalizedRoot.toRealPath()
            val realResolved = resolved.toRealPath()
            require(realResolved.startsWith(realRoot)) {
                "Ontology path '$rawPath' resolves outside allowed root '${root.path}'."
            }
            return realResolved.toFile()
        }
        return resolved.toFile()
    }

    private fun open(path: String, near: File?): InputStream {
        val tried = candidates(path, near)
        tried.firstOrNull { it.isFile }?.let {
            logger.info("Resolved $path to ${it.path}")
            resolvedFiles += it.absoluteFile
            return it.inputStream()
        }
        if (!isAbsoluteOrRooted(path, File(path), parsePath(path))) {
            javaClass.classLoader.getResourceAsStream(path)?.let { return it }
        }
        // Not logged here: the processor reports it once, at the annotated symbol.
        throw FileNotFoundException(
            path = path,
            context = near?.let { ErrorContext.forFile(it.path) },
            cause = java.io.FileNotFoundException("tried ${tried.joinToString { it.path }} and the processor class path"),
        )
    }

    /**
     * Creates empty context for cases where context is not provided.
     */
    public fun createEmptyContext(): JsonLdContext {
        return JsonLdContext(
            prefixes = emptyMap(),
            propertyMappings = emptyMap(),
            typeMappings = emptyMap()
        )
    }

    /**
     * Creates ontology classes from SHACL shapes as fallback.
     */
    public fun createClassesFromShapes(shapes: List<ShaclShape>): List<OntologyClass> {
        return shapes.map { shape ->
            OntologyClass(
                classIri = shape.targetClass,
                className = VocabularyMapper.extractLocalName(shape.targetClass)
            )
        }
    }

    private companion object {
        /** Directories that follow `src/<sourceSet>` in a source tree. */
        val SOURCE_LANGUAGE_DIRS = setOf("kotlin", "java", "scala", "groovy")
    }
}
