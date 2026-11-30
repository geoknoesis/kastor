// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.parsers

import com.geoknoesis.kastor.gen.processor.api.model.NumericBoundKind
import com.geoknoesis.kastor.gen.processor.api.model.ShaclInValue
import com.geoknoesis.kastor.gen.processor.api.model.ShaclNumericBound
import com.geoknoesis.kastor.gen.processor.api.model.ShaclPattern
import com.geoknoesis.kastor.gen.processor.api.model.ShaclProperty
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShapeConstraint
import com.geoknoesis.kastor.rdf.Direction
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.LangString
import com.geoknoesis.kastor.rdf.RdfTerm
import com.geoknoesis.kastor.rdf.TypedLiteral
import com.geoknoesis.kastor.rdf.xsd.XsdFloating
import com.geoknoesis.kastor.rdf.xsd.XsdLexical
import com.geoknoesis.kastor.rdf.xsd.XsdNumbers
import com.google.devtools.ksp.processing.KSPLogger
import org.apache.jena.rdf.model.Literal
import org.apache.jena.rdf.model.Model
import org.apache.jena.rdf.model.Property
import org.apache.jena.rdf.model.RDFNode
import org.apache.jena.rdf.model.Resource
import org.apache.jena.vocabulary.RDF
import org.apache.jena.vocabulary.RDFS
import java.math.BigDecimal

/**
 * Helper for parsing SHACL Core logical, shape-based, language, closure, and property-pair constraints
 * (`sh:node`, `sh:and`, `sh:or`, `sh:not`, `sh:xone`, `sh:qualifiedValueShape`, `sh:uniqueLang`,
 * `sh:languageIn`, `sh:closed`, `sh:ignoredProperties`, `sh:equals`, `sh:disjoint`, `sh:lessThan`,
 * `sh:lessThanOrEquals`) and flagging constructs that embedded validation cannot check inline.
 */
internal class ShaclCoreParserSupport(
    private val model: Model,
    private val logger: KSPLogger,
) {
    internal companion object {
        const val SHACL_NS: String = "http://www.w3.org/ns/shacl#"
        const val RDF_NS: String = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
        const val XSD_NS: String = "http://www.w3.org/2001/XMLSchema#"
        const val OWL_CLASS: String = "http://www.w3.org/2002/07/owl#Class"
    }

    fun p(local: String): Property = model.createProperty(SHACL_NS + local)

    fun label(resource: Resource): String =
        if (resource.isURIResource) "<${resource.uri}>" else "_:${resource.id.labelString}"

    fun iri(node: RDFNode?): String? = node?.takeIf { it.isURIResource }?.asResource()?.uri

    fun single(resource: Resource, property: Property, what: String, context: String): RDFNode? {
        val values = resource.listProperties(property).toList().map { it.`object` }
        if (values.size > 1) {
            logger.warn("$context: multiple $what values ${values.map { it.toString() }.sorted()}; using the first in sorted order")
        }
        return values.minByOrNull { it.toString() }
    }

    fun text(resource: Resource, property: Property): String? {
        val literals = resource.listProperties(property).toList().mapNotNull { it.`object`.takeIf { n -> n.isLiteral }?.asLiteral() }
        return (literals.firstOrNull { it.language.isNullOrEmpty() }
            ?: literals.firstOrNull { it.language.equals("en", ignoreCase = true) }
            ?: literals.minByOrNull { it.language })?.lexicalForm
    }

    fun int(node: RDFNode?, what: String, context: String): Int? {
        if (node == null) return null
        val value = node.takeIf { it.isLiteral }?.asLiteral()?.lexicalForm?.trim()?.toIntOrNull()
        if (value == null) logger.warn("$context: $what value $node is not an integer; ignored")
        return value
    }

    fun booleanFlag(resource: Resource, property: Property, what: String, context: String): Boolean =
        single(resource, property, what, context)
            ?.takeIf { it.isLiteral }?.asLiteral()?.lexicalForm?.trim() in setOf("true", "1")

    fun number(node: RDFNode?, what: String, context: String): BigDecimal? {
        if (node == null) return null
        val value = node.takeIf { it.isLiteral }?.asLiteral()?.let { boundValue(it.lexicalForm, it.datatypeURI) }
        if (value == null) logger.warn("$context: $what value $node is not numeric; not generated (SHACL validation still applies)")
        return value
    }

    fun boundValue(lexical: String, datatype: String?): BigDecimal? {
        val trimmed = XsdNumbers.trimXmlWhitespace(lexical)
        if (datatype != null && XsdLexical.isValid(datatype, trimmed) == false) return null
        val finite = XsdNumbers.parseFloating(trimmed) as? XsdFloating.Finite ?: return null
        return (if (finite.negative) finite.magnitude.negate() else finite.magnitude).toBigDecimalOrNull()
    }

    fun rdfList(head: RDFNode?): List<RDFNode> {
        val out = mutableListOf<RDFNode>()
        var current: Resource? = head?.takeIf { it.isResource }?.asResource()
        val seen = HashSet<Resource>()
        val first = model.createProperty(RDF_NS + "first")
        val rest = model.createProperty(RDF_NS + "rest")
        while (current != null && current.uri != RDF_NS + "nil" && seen.add(current)) {
            current.getProperty(first)?.let { out += it.`object` }
            current = current.getProperty(rest)?.`object`?.takeIf { it.isResource }?.asResource()
        }
        return out
    }

    fun targetClassesOf(shape: Resource): List<String> {
        val explicit = shape.listProperties(p("targetClass")).toList().mapNotNull { stmt ->
            val node = stmt.`object`
            if (node.isURIResource) node.asResource().uri
            else {
                logger.warn("Shape ${label(shape)}: sh:targetClass $node is not an IRI; ignored")
                null
            }
        }
        val implicit = if (shape.isURIResource &&
            (shape.hasProperty(RDF.type, RDFS.Class) || shape.hasProperty(RDF.type, model.createResource(OWL_CLASS)))
        ) listOf(shape.uri) else emptyList()
        return (explicit + implicit).distinct().sorted()
    }

    fun iriListProperty(resource: Resource, localName: String): List<String> =
        resource.listProperties(p(localName)).toList()
            .mapNotNull { iri(it.`object`) }
            .distinct()
            .sorted()

    fun ignoredProperties(resource: Resource): List<String> =
        resource.listProperties(p("ignoredProperties")).toList()
            .flatMap { rdfList(it.`object`) }
            .mapNotNull { iri(it) }
            .distinct()
            .sorted()

    fun languageIn(resource: Resource): List<String>? {
        val stmts = resource.listProperties(p("languageIn")).toList()
        if (stmts.isEmpty()) return null
        return stmts.flatMap { rdfList(it.`object`) }
            .mapNotNull { it.takeIf { n -> n.isLiteral }?.asLiteral()?.lexicalForm }
            .distinct()
    }

    fun directPropertyPaths(shapeResource: Resource): List<String> =
        shapeResource.listProperties(p("property")).toList()
            .mapNotNull { it.`object`.takeIf { n -> n.isResource }?.asResource() }
            .mapNotNull { propShape -> iri(propShape.getProperty(p("path"))?.`object`) }
            .distinct()
            .sorted()

    fun extractInValues(resource: Resource, context: String): List<ShaclInValue>? =
        resource.getProperty(p("in"))?.`object`?.let { head ->
            rdfList(head).mapNotNull { member ->
                when {
                    member.isURIResource -> ShaclInValue(value = member.asResource().uri, isIri = true)
                    member.isLiteral -> {
                        val literal: Literal = member.asLiteral()
                        val language = literal.language?.takeIf { it.isNotEmpty() }
                        val direction = if (language != null) {
                            literal.asNode().literalBaseDirection?.let { Direction.fromToken(it.direction()) }
                        } else null
                        ShaclInValue(
                            value = literal.lexicalForm,
                            isIri = false,
                            datatype = literal.datatypeURI,
                            language = language,
                            direction = direction,
                        )
                    }
                    else -> {
                        logger.warn("$context: blank node in sh:in ignored")
                        null
                    }
                }
            }
        }

    fun extractNumericBounds(resource: Resource, context: String): List<ShaclNumericBound> =
        NumericBoundKind.entries.mapNotNull { kind ->
            val node = single(resource, p(kind.shaclName), "sh:${kind.shaclName}", context)
            number(node, "sh:${kind.shaclName}", context)?.let { value ->
                ShaclNumericBound(kind, value, node!!.asLiteral().datatypeURI)
            }
        }

    fun extractHasValueTerms(resource: Resource, context: String): List<RdfTerm> =
        resource.listProperties(p("hasValue")).toList()
            .map { requiredTerm(it.`object`, context) }
            .distinct()
            .sortedBy { it.toString() }

    fun requiredTerm(node: RDFNode, context: String): RdfTerm {
        if (node.isURIResource) return Iri(node.asResource().uri)
        require(node.isLiteral) { "$context: generated sh:hasValue supports IRI and literal constants" }
        val value = node.asLiteral()
        val language = value.language
        if (language.isNotEmpty()) {
            val direction = value.asNode().literalBaseDirection?.let { Direction.fromToken(it.direction()) }
            return LangString(value.lexicalForm, language, direction)
        }
        return TypedLiteral(value.lexicalForm, Iri(value.datatypeURI ?: (XSD_NS + "string")))
    }

    fun detectUnsupportedConstructs(resource: Resource, context: String): List<String> {
        val notes = mutableListOf<String>()
        if (resource.hasProperty(p("sparql"))) notes += "$context uses sh:sparql (requires external SHACL validator)"
        if (resource.hasProperty(p("rule"))) notes += "$context uses sh:rule (requires external SHACL validator)"
        if (resource.hasProperty(p("expression"))) notes += "$context uses sh:expression (requires external SHACL validator)"
        // Non-numeric comparison bounds (e.g. xsd:date minInclusive) cannot be represented in ShaclNumericBound.
        NumericBoundKind.entries.forEach { kind ->
            val node = resource.getProperty(p(kind.shaclName))?.`object`
            if (node != null && node.isLiteral && boundValue(node.asLiteral().lexicalForm, node.asLiteral().datatypeURI) == null) {
                notes += "$context uses non-numeric sh:${kind.shaclName} ($node)"
            }
        }
        return notes
    }

    fun extractListShapes(
        resource: Resource,
        localName: String,
        context: String,
        visiting: Set<Resource>,
        propertyExtractor: (Resource, String, Set<Resource>) -> List<ShaclProperty>,
    ): List<ShaclShapeConstraint> =
        resource.listProperties(p(localName)).toList()
            .flatMap { rdfList(it.`object`) }
            .mapNotNull { it.takeIf { n -> n.isResource }?.asResource() }
            .map { parseShapeConstraint(it, "$context/sh:$localName", visiting, propertyExtractor) }

    fun extractDirectShapes(
        resource: Resource,
        localName: String,
        context: String,
        visiting: Set<Resource>,
        propertyExtractor: (Resource, String, Set<Resource>) -> List<ShaclProperty>,
    ): List<ShaclShapeConstraint> =
        resource.listProperties(p(localName)).toList()
            .mapNotNull { it.`object`.takeIf { n -> n.isResource }?.asResource() }
            .map { parseShapeConstraint(it, "$context/sh:$localName", visiting, propertyExtractor) }

    fun parseShapeConstraint(
        shapeResource: Resource,
        context: String,
        visiting: Set<Resource>,
        propertyExtractor: (Resource, String, Set<Resource>) -> List<ShaclProperty>,
    ): ShaclShapeConstraint {
        val shapeIri = iri(shapeResource)
        val targets = targetClassesOf(shapeResource)
        val singleTarget = targets.singleOrNull()
        if (shapeResource in visiting) {
            return ShaclShapeConstraint(shapeIri = shapeIri, targetClass = singleTarget)
        }
        val nextVisiting = visiting + shapeResource
        val shapeCtx = "$context (${label(shapeResource)})"
        val pattern = single(shapeResource, p("pattern"), "sh:pattern", shapeCtx)?.takeIf { it.isLiteral }?.asLiteral()?.lexicalForm
        val patternFlags = single(shapeResource, p("flags"), "sh:flags", shapeCtx)?.takeIf { it.isLiteral }?.asLiteral()?.lexicalForm
        val properties = propertyExtractor(shapeResource, "Shape ${label(shapeResource)}", nextVisiting)
        val unsupported = detectUnsupportedConstructs(shapeResource, shapeCtx).toMutableList()

        // A named shape with zero statements in the parsed SHACL graph cannot be verified inline unless it's a target shape.
        val hasAnyStatement = shapeResource.listProperties().hasNext()
        if (shapeIri != null && !hasAnyStatement) {
            unsupported += "$context references external shape <$shapeIri> with no definition in this SHACL graph"
        }

        return ShaclShapeConstraint(
            shapeIri = shapeIri,
            targetClass = singleTarget,
            datatype = iri(single(shapeResource, p("datatype"), "sh:datatype", shapeCtx)),
            nodeKind = iri(single(shapeResource, p("nodeKind"), "sh:nodeKind", shapeCtx)),
            classIri = iri(single(shapeResource, p("class"), "sh:class", shapeCtx)),
            minLength = int(single(shapeResource, p("minLength"), "sh:minLength", shapeCtx), "sh:minLength", shapeCtx),
            maxLength = int(single(shapeResource, p("maxLength"), "sh:maxLength", shapeCtx), "sh:maxLength", shapeCtx),
            patterns = listOfNotNull(pattern?.let { ShaclPattern(it, patternFlags) }),
            numericBounds = extractNumericBounds(shapeResource, shapeCtx),
            inValuesTyped = extractInValues(shapeResource, shapeCtx),
            hasValueTerms = extractHasValueTerms(shapeResource, shapeCtx),
            languageIn = languageIn(shapeResource),
            uniqueLang = booleanFlag(shapeResource, p("uniqueLang"), "sh:uniqueLang", shapeCtx),
            closed = booleanFlag(shapeResource, p("closed"), "sh:closed", shapeCtx),
            ignoredProperties = ignoredProperties(shapeResource),
            directPropertyPaths = directPropertyPaths(shapeResource),
            properties = properties,
            nodeShapes = extractDirectShapes(shapeResource, "node", shapeCtx, nextVisiting, propertyExtractor),
            andShapes = extractListShapes(shapeResource, "and", shapeCtx, nextVisiting, propertyExtractor),
            orShapes = extractListShapes(shapeResource, "or", shapeCtx, nextVisiting, propertyExtractor),
            notShapes = extractDirectShapes(shapeResource, "not", shapeCtx, nextVisiting, propertyExtractor),
            xoneShapes = extractListShapes(shapeResource, "xone", shapeCtx, nextVisiting, propertyExtractor),
            deactivated = booleanFlag(shapeResource, p("deactivated"), "sh:deactivated", shapeCtx),
            unsupportedConstraints = unsupported,
        )
    }
}
