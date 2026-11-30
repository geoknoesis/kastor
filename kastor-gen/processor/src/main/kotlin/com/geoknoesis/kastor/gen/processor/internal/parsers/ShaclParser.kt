// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.parsers

import com.geoknoesis.kastor.gen.processor.api.model.NumericBoundKind
import com.geoknoesis.kastor.gen.processor.api.model.ShaclProperty
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShapeConstraint
import com.geoknoesis.kastor.rdf.Iri
import com.google.devtools.ksp.processing.KSPLogger
import org.apache.jena.rdf.model.Model
import org.apache.jena.rdf.model.ModelFactory
import org.apache.jena.rdf.model.Resource
import org.apache.jena.vocabulary.RDF
import org.apache.jena.vocabulary.RDFS
import java.io.InputStream
import java.io.StringReader
import java.math.BigDecimal

/**
 * Parser for SHACL (Shapes Constraint Language) files.
 * Extracts NodeShapes and their property constraints for code generation.
 * Uses Apache Jena for proper RDF parsing.
 *
 * ## Error handling
 * - A Turtle syntax error, or a shape that cannot be extracted, is thrown as an [IllegalArgumentException], so
 *   callers never mistake a broken file for an ontology without shapes. The parser does not log it: the processor
 *   reports it once, at the annotated symbol, and continues with its other requests.
 * - Constructs the generator cannot represent are skipped with a [KSPLogger.warn] naming the shape and
 *   property (complex property paths, untyped properties, literal-valued `sh:property`, shapes without a
 *   target class, ...); one bad shape never prevents the remaining shapes from being extracted.
 *
 * ## Supported SHACL Core constructs
 * - Blank-node node shapes (synthetic IRI `urn:kastor:shape:<targetClass>`) and implicit class targets.
 * - Value & cardinality constraints: `sh:datatype`, `sh:class`, `sh:nodeKind`, `sh:minCount`, `sh:maxCount`,
 *   `sh:minLength`, `sh:maxLength`, `sh:pattern`/`sh:flags`, `sh:minInclusive`/`sh:maxInclusive`/
 *   `sh:minExclusive`/`sh:maxExclusive`, `sh:in`, `sh:hasValue`, `sh:uniqueLang`, `sh:languageIn`.
 * - Property-pair comparisons: `sh:equals`, `sh:disjoint`, `sh:lessThan`, `sh:lessThanOrEquals`.
 * - Shape & logical constraints: `sh:node`, `sh:and`, `sh:or`, `sh:not`, `sh:xone`, `sh:closed`/
 *   `sh:ignoredProperties`, `sh:qualifiedValueShape` (+ `sh:qualifiedMinCount`/`sh:qualifiedMaxCount`/
 *   `sh:qualifiedValueShapesDisjoint`).
 * - Inheritance: `sh:node` on a node shape (when targeting a class) and `rdfs:subClassOf` populate
 *   [ShaclShape.parentClasses].
 */
public class ShaclParser(private val logger: KSPLogger) {

    public companion object {
        private const val SHACL_NS = ShaclCoreParserSupport.SHACL_NS
        private const val RDF_LANG_STRING = "${ShaclCoreParserSupport.RDF_NS}langString"
    }

    /**
     * Parses a SHACL file and extracts NodeShapes.
     *
     * @param inputStream The SHACL file input stream
     * @return List of extracted SHACL shapes, sorted by target class
     * @throws IllegalArgumentException if the content is not valid Turtle or a shape cannot be extracted
     */
    public fun parseShacl(inputStream: InputStream): List<ShaclShape> {
        val content = inputStream.bufferedReader().use { it.readText() }
        return parseShaclContent(content)
    }

    /**
     * Parses SHACL content from a string using Apache Jena.
     *
     * @param content The SHACL content as string
     * @return List of extracted SHACL shapes, sorted by target class
     * @throws IllegalArgumentException if the content is not valid Turtle or a shape cannot be extracted
     */
    public fun parseShaclContent(content: String): List<ShaclShape> {
        val model = ModelFactory.createDefaultModel()
        try {
            model.read(StringReader(content), null, "TURTLE")
        } catch (e: Exception) {
            throw IllegalArgumentException("invalid SHACL Turtle: ${e.message}", e)
        }
        logger.info("Successfully parsed SHACL file with ${model.size()} triples")
        return Extraction(model).run()
    }

    private inner class Extraction(private val model: Model) {
        private val core = ShaclCoreParserSupport(model, logger)

        fun run(): List<ShaclShape> {
            val nodeShapeClass = model.createResource(SHACL_NS + "NodeShape")
            val candidates = (model.listSubjectsWithProperty(RDF.type, nodeShapeClass).toList() +
                model.listSubjectsWithProperty(core.p("targetClass")).toList())
                .distinct()
            logger.info("Found ${candidates.size} NodeShapes")

            val shapes = mutableListOf<ShaclShape>()
            candidates.sortedBy { core.label(it) }.forEach { shapeResource ->
                try {
                    shapes += extractShape(shapeResource)
                } catch (e: Exception) {
                    throw IllegalArgumentException("failed to extract SHACL shape ${core.label(shapeResource)}: ${e.message}", e)
                }
            }
            return shapes.sortedWith(compareBy({ it.targetClass }, { it.shapeIri }))
        }

        private fun extractShape(shapeResource: Resource): List<ShaclShape> {
            val targets = core.targetClassesOf(shapeResource)
            if (targets.isEmpty()) {
                logger.warn("Shape ${core.label(shapeResource)} has no sh:targetClass; no type is generated for it")
                return emptyList()
            }
            val shapeLabel = "Shape ${core.label(shapeResource)}"
            val unsupported = core.detectUnsupportedConstructs(shapeResource, shapeLabel).toMutableList()
            val properties = extractPropertiesFromShape(shapeResource, shapeLabel, setOf(shapeResource), unsupported)

            val nodeResources = shapeResource.listProperties(core.p("node")).toList()
                .mapNotNull { it.`object`.takeIf { n -> n.isResource }?.asResource() }
            val parentsFromNode = nodeResources.flatMap { core.targetClassesOf(it) }
            val helperNodeShapes = nodeResources
                .filter { core.targetClassesOf(it).isEmpty() }
                .map { core.parseShapeConstraint(it, "$shapeLabel/sh:node", setOf(shapeResource), ::extractNestedProperties) }

            val andShapes = core.extractListShapes(shapeResource, "and", shapeLabel, setOf(shapeResource), ::extractNestedProperties)
            val orShapes = core.extractListShapes(shapeResource, "or", shapeLabel, setOf(shapeResource), ::extractNestedProperties)
            val notShapes = core.extractDirectShapes(shapeResource, "not", shapeLabel, setOf(shapeResource), ::extractNestedProperties)
            val xoneShapes = core.extractListShapes(shapeResource, "xone", shapeLabel, setOf(shapeResource), ::extractNestedProperties)
            val closed = core.booleanFlag(shapeResource, core.p("closed"), "sh:closed", shapeLabel)
            val ignoredProperties = core.ignoredProperties(shapeResource)
            val directPaths = core.directPropertyPaths(shapeResource)
            val deactivated = core.booleanFlag(shapeResource, core.p("deactivated"), "sh:deactivated", shapeLabel)

            return targets.map { targetClass ->
                val shapeIri = if (shapeResource.isURIResource) shapeResource.uri else "urn:kastor:shape:$targetClass"
                val parentsFromSubclass = model.createResource(targetClass).listProperties(RDFS.subClassOf).toList()
                    .mapNotNull { it.`object`.takeIf { n -> n.isURIResource }?.asResource()?.uri }
                val parents = (parentsFromNode + parentsFromSubclass).filter { it != targetClass }.distinct().sorted()
                logger.info("Extracted shape: $shapeIri -> $targetClass with ${properties.size} properties")
                ShaclShape(
                    shapeIri = shapeIri,
                    targetClass = targetClass,
                    properties = properties,
                    parentClasses = parents,
                    deactivated = deactivated,
                    closed = closed,
                    ignoredProperties = ignoredProperties,
                    directPropertyPaths = directPaths,
                    nodeShapes = helperNodeShapes,
                    andShapes = andShapes,
                    orShapes = orShapes,
                    notShapes = notShapes,
                    xoneShapes = xoneShapes,
                    unsupportedConstraints = unsupported.distinct(),
                )
            }
        }

        private fun extractNestedProperties(
            shapeResource: Resource,
            shapeLabel: String,
            visiting: Set<Resource>,
        ): List<ShaclProperty> = extractPropertiesFromShape(shapeResource, shapeLabel, visiting, unsupportedOut = null)

        private fun extractPropertiesFromShape(
            shapeResource: Resource,
            shapeLabel: String,
            visiting: Set<Resource>,
            unsupportedOut: MutableList<String>?,
        ): List<ShaclProperty> {
            val propertyResources = mutableListOf<Resource>()
            shapeResource.listProperties(core.p("property")).toList().forEach { propertyStmt ->
                val node = propertyStmt.`object`
                if (!node.isResource) {
                    logger.warn("$shapeLabel: sh:property value $node is a literal, not a property shape; skipped")
                    return@forEach
                }
                propertyResources += node.asResource()
            }

            // Pre-extract qualifiedValueShape constraints for sibling disjointness (SHACL 4.7.1).
            val qvsByProperty = LinkedHashMap<Resource, ShaclShapeConstraint>()
            propertyResources.forEach { propRes ->
                val qvsNode = core.single(propRes, core.p("qualifiedValueShape"), "sh:qualifiedValueShape", shapeLabel)
                    ?.takeIf { it.isResource }?.asResource()
                if (qvsNode != null) {
                    qvsByProperty[propRes] = core.parseShapeConstraint(
                        qvsNode, "$shapeLabel/sh:qualifiedValueShape", visiting, ::extractNestedProperties,
                    )
                }
            }

            val properties = propertyResources.mapNotNull { propRes ->
                val qvs = qvsByProperty[propRes]
                val siblings = if (qvs != null) {
                    qvsByProperty.entries.filter { it.key != propRes }.map { it.value }
                } else emptyList()
                extractProperty(propRes, shapeLabel, visiting, qvs, siblings, unsupportedOut)
            }

            // Deterministic order regardless of blank-node identity.
            return properties.sortedWith(compareBy({ it.path }, { it.name }))
        }

        private fun extractProperty(
            propertyShape: Resource,
            shapeLabel: String,
            visiting: Set<Resource>,
            qvsConstraint: ShaclShapeConstraint?,
            siblingQvs: List<ShaclShapeConstraint>,
            unsupportedOut: MutableList<String>?,
        ): ShaclProperty? {
            val pathNode = core.single(propertyShape, core.p("path"), "sh:path", shapeLabel)
            if (pathNode == null) {
                logger.warn("$shapeLabel: property shape ${core.label(propertyShape)} has no sh:path; skipped")
                return null
            }
            if (!pathNode.isURIResource) {
                val msg = "$shapeLabel: property shape ${core.label(propertyShape)} uses a complex sh:path (inverse/sequence/alternative); skipped"
                logger.warn(msg)
                unsupportedOut?.add(msg)
                return null
            }
            val path = pathNode.asResource().uri
            val context = "$shapeLabel, property <$path>"

            val nodeShapes = core.extractDirectShapes(propertyShape, "node", context, visiting, ::extractNestedProperties)
            val andShapes = core.extractListShapes(propertyShape, "and", context, visiting, ::extractNestedProperties)
            val orShapes = core.extractListShapes(propertyShape, "or", context, visiting, ::extractNestedProperties)
            val notShapes = core.extractDirectShapes(propertyShape, "not", context, visiting, ::extractNestedProperties)
            val xoneShapes = core.extractListShapes(propertyShape, "xone", context, visiting, ::extractNestedProperties)
            val uniqueLang = core.booleanFlag(propertyShape, core.p("uniqueLang"), "sh:uniqueLang", context)
            val languageIn = core.languageIn(propertyShape)
            val equalsPaths = core.iriListProperty(propertyShape, "equals")
            val disjointPaths = core.iriListProperty(propertyShape, "disjoint")
            val lessThanPaths = core.iriListProperty(propertyShape, "lessThan")
            val lessThanOrEqualsPaths = core.iriListProperty(propertyShape, "lessThanOrEquals")
            val qvsDisjoint = core.booleanFlag(propertyShape, core.p("qualifiedValueShapesDisjoint"), "sh:qualifiedValueShapesDisjoint", context)

            val typing = resolvePropertyTyping(
                propertyShape, context, qvsConstraint, uniqueLang, languageIn,
                andShapes, orShapes, notShapes, xoneShapes,
                equalsPaths, disjointPaths, lessThanPaths, lessThanOrEqualsPaths,
            ) ?: return null

            val name = core.text(propertyShape, core.p("name")) ?: path.substringAfterLast('#').substringAfterLast('/')
            val description = core.text(propertyShape, core.p("description")) ?: ""
            val requiredTerms = core.extractHasValueTerms(propertyShape, context)
            val requiredText = requiredTerms.map {
                when (it) {
                    is Iri -> it.value
                    is com.geoknoesis.kastor.rdf.Literal -> it.lexical
                    else -> error("Unexpected sh:hasValue term: $it")
                }
            }.distinct()
            val inValuesTyped = core.extractInValues(propertyShape, context)
            val bounds = core.extractNumericBounds(propertyShape, context)
            fun bound(kind: NumericBoundKind): BigDecimal? = bounds.firstOrNull { it.kind == kind }?.value

            return ShaclProperty(
                path = path,
                name = name,
                description = description,
                datatype = typing.datatype,
                targetClass = typing.targetClass,
                minCount = core.int(core.single(propertyShape, core.p("minCount"), "sh:minCount", context), "sh:minCount", context),
                maxCount = core.int(core.single(propertyShape, core.p("maxCount"), "sh:maxCount", context), "sh:maxCount", context),
                minLength = core.int(core.single(propertyShape, core.p("minLength"), "sh:minLength", context), "sh:minLength", context),
                maxLength = core.int(core.single(propertyShape, core.p("maxLength"), "sh:maxLength", context), "sh:maxLength", context),
                pattern = core.single(propertyShape, core.p("pattern"), "sh:pattern", context)?.takeIf { it.isLiteral }?.asLiteral()?.lexicalForm,
                patternFlags = core.single(propertyShape, core.p("flags"), "sh:flags", context)?.takeIf { it.isLiteral }?.asLiteral()?.lexicalForm,
                minInclusive = bound(NumericBoundKind.MIN_INCLUSIVE),
                maxInclusive = bound(NumericBoundKind.MAX_INCLUSIVE),
                minExclusive = bound(NumericBoundKind.MIN_EXCLUSIVE),
                maxExclusive = bound(NumericBoundKind.MAX_EXCLUSIVE),
                numericBoundsTyped = bounds,
                inValues = inValuesTyped?.map { it.value },
                inValuesTyped = inValuesTyped,
                hasValue = requiredText.firstOrNull(),
                additionalHasValues = requiredText.drop(1),
                hasValueTerms = requiredTerms,
                nodeKind = typing.nodeKind,
                qualifiedValueShape = core.iri(core.single(propertyShape, core.p("qualifiedValueShape"), "sh:qualifiedValueShape", context)),
                qualifiedMinCount = core.int(core.single(propertyShape, core.p("qualifiedMinCount"), "sh:qualifiedMinCount", context), "sh:qualifiedMinCount", context),
                qualifiedMaxCount = core.int(core.single(propertyShape, core.p("qualifiedMaxCount"), "sh:qualifiedMaxCount", context), "sh:qualifiedMaxCount", context),
                severity = core.iri(core.single(propertyShape, core.p("severity"), "sh:severity", context)),
                message = core.text(propertyShape, core.p("message")),
                deactivated = core.booleanFlag(propertyShape, core.p("deactivated"), "sh:deactivated", context),
                qualifiedValueShapeConstraint = qvsConstraint,
                qualifiedValueShapesDisjoint = qvsDisjoint,
                siblingQualifiedValueShapes = if (qvsDisjoint) siblingQvs else emptyList(),
                uniqueLang = uniqueLang,
                languageIn = languageIn,
                equalsPaths = equalsPaths,
                disjointPaths = disjointPaths,
                lessThanPaths = lessThanPaths,
                lessThanOrEqualsPaths = lessThanOrEqualsPaths,
                nodeShapes = nodeShapes,
                andShapes = andShapes,
                orShapes = orShapes,
                notShapes = notShapes,
                xoneShapes = xoneShapes,
                targetClassInferredFromNode = typing.targetClassInferredFromNode,
                typeInferredFromLogical = typing.typeInferredFromLogical,
                unsupportedConstraints = core.detectUnsupportedConstructs(propertyShape, context),
            )
        }

        private fun resolvePropertyTyping(
            propertyShape: Resource,
            context: String,
            qvsConstraint: ShaclShapeConstraint?,
            uniqueLang: Boolean,
            languageIn: List<String>?,
            andShapes: List<ShaclShapeConstraint>,
            orShapes: List<ShaclShapeConstraint>,
            notShapes: List<ShaclShapeConstraint>,
            xoneShapes: List<ShaclShapeConstraint>,
            equalsPaths: List<String>,
            disjointPaths: List<String>,
            lessThanPaths: List<String>,
            lessThanOrEqualsPaths: List<String>,
        ): ResolvedTyping? {
            var datatype = core.iri(core.single(propertyShape, core.p("datatype"), "sh:datatype", context))
            var targetClass = core.iri(core.single(propertyShape, core.p("class"), "sh:class", context))
            var nodeKind = core.iri(core.single(propertyShape, core.p("nodeKind"), "sh:nodeKind", context))
            var fromNode = false
            var fromLogical = false

            if (datatype == null && targetClass == null) {
                core.single(propertyShape, core.p("node"), "sh:node", context)?.takeIf { it.isResource }?.asResource()?.let { referenced ->
                    val classes = core.targetClassesOf(referenced)
                    if (classes.size == 1) {
                        targetClass = classes.single()
                        fromNode = true
                    } else {
                        logger.warn("$context: sh:node ${core.label(referenced)} has no single sh:targetClass; exposed as an IRI")
                        if (nodeKind == null) {
                            nodeKind = SHACL_NS + "IRI"
                            fromLogical = true
                        }
                    }
                }
            }

            if (datatype == null && targetClass == null) {
                val logicalMembers = orShapes + xoneShapes + andShapes
                if (logicalMembers.isNotEmpty()) {
                    val classes = logicalMembers.mapNotNull { it.classIri ?: it.targetClass }.distinct()
                    val datatypes = logicalMembers.mapNotNull { it.datatype }.distinct()
                    when {
                        classes.size == 1 && datatypes.isEmpty() -> { targetClass = classes.single(); fromLogical = true }
                        datatypes.size == 1 && classes.isEmpty() -> { datatype = datatypes.single(); fromLogical = true }
                        classes.isNotEmpty() && datatypes.isEmpty() -> {
                            logger.warn("$context: sh:or/sh:xone over several classes $classes; exposed as an IRI")
                            if (nodeKind == null) { nodeKind = SHACL_NS + "IRI"; fromLogical = true }
                        }
                        else -> logger.warn("$context: sh:or/sh:xone mixing datatypes $datatypes and classes $classes; exposed as a lexical string")
                    }
                    if (nodeKind == null && targetClass == null && datatype == null && classes.isEmpty()) {
                        nodeKind = SHACL_NS + "Literal"
                        fromLogical = true
                    }
                }
            }

            if (datatype == null && targetClass == null && nodeKind == null) {
                when {
                    qvsConstraint != null -> {
                        // sh:qualifiedValueShape constrains a subset of values on the path, not necessarily all values.
                        nodeKind = when {
                            qvsConstraint.classIri != null || qvsConstraint.targetClass != null -> SHACL_NS + "BlankNodeOrIRI"
                            qvsConstraint.datatype != null -> SHACL_NS + "Literal"
                            else -> qvsConstraint.nodeKind ?: (SHACL_NS + "IRIOrLiteral")
                        }
                        fromLogical = true
                    }
                    uniqueLang || languageIn != null -> {
                        datatype = RDF_LANG_STRING
                        fromLogical = true
                    }
                    notShapes.isNotEmpty() || equalsPaths.isNotEmpty() || disjointPaths.isNotEmpty() ||
                        lessThanPaths.isNotEmpty() || lessThanOrEqualsPaths.isNotEmpty() -> {
                        nodeKind = SHACL_NS + "IRIOrLiteral"
                        fromLogical = true
                    }
                    else -> {
                        logger.warn("$context: no sh:datatype, sh:class, sh:node or sh:nodeKind; skipped")
                        return null
                    }
                }
            }

            return ResolvedTyping(datatype, targetClass, nodeKind, fromNode, fromLogical)
        }
    }

    private data class ResolvedTyping(
        val datatype: String?,
        val targetClass: String?,
        val nodeKind: String?,
        val targetClassInferredFromNode: Boolean,
        val typeInferredFromLogical: Boolean,
    )
}
