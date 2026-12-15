// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.holon

import com.geoknoesis.kastor.rdf.*
import com.geoknoesis.kastor.rdf.shacl.*

/** Scope and shapes are retained alongside the normal Kastor SHACL report. */
public class HolonValidation internal constructor(
  public val resolution: HolonResolution,
  shapeGraphNames: Set<Iri>,
  public val effectiveShapes: RdfGraph,
  public val entailmentRegime: Iri,
  public val report: ValidationReport,
) {
  public val shapeGraphNames: Set<Iri> = frozenSet(shapeGraphNames)
}

/**
 * Validate only the explicitly selected scope against H's explicit, single-hop shape imports.
 * [shapes] must be a separately supplied dataset with one shared blank-node scope. It never enters G.
 * Shapes are checked before domain validation; syntax failures are distinct from ordinary violations.
 * This helper supports simple entailment without ontology inputs.
 *
 * @throws HolonException with [HolonError.UNSUPPORTED_CAPABILITY] for another entailment regime or an unsupported
 *   SHACL feature, [HolonError.MISSING_SHAPES_GRAPH] for an imported graph missing from [shapes],
 *   [HolonError.ILL_FORMED_SHAPES_GRAPH] for an effective shapes union that is not well-formed SHACL, or the
 *   condition of an invalid declaration of the context
 * @throws ShaclValidationException (unchecked) for resource limits or execution failures of the validator
 */
@JvmOverloads
@Throws(HolonException::class)
public fun HolonContext.validate(
  holon: RdfResource,
  shapes: Map<Iri, RdfGraph>,
  scope: HolonScope = HolonScope.DIRECT,
  entailmentRegime: Iri = Iri("http://www.w3.org/ns/entailment/Simple"),
  validator: ShaclValidator = HolonValidators.default,
): HolonValidation {
  if (entailmentRegime != Iri("http://www.w3.org/ns/entailment/Simple")) {
    fail(HolonError.UNSUPPORTED_CAPABILITY, "Scoped validation supports simple entailment")
  }
  val resolution = resolve(holon, scope)
  val names = shapeGraphNames(holon)
  val effective = effectiveShapes(holon, shapes).snapshot()
  // Disable discovery from data and automatic owl:imports; only M selects this effective graph.
  val syntax = try {
    validator.validate(effective, HolonShapeSyntax.graph)
  } catch (error: ShaclValidationException) {
    // The bundled syntax shapes are not the caller's; failing to compile them is an internal error.
    if (error.definitionFailure()) throw IllegalStateException("The bundled SHACL syntax shapes could not be compiled", error)
    throw error
  }
  if (!syntax.isValid) {
    val details = syntax.violations.take(5).joinToString("; ") { "${it.focusNode}: ${it.message}" }
    fail(
      HolonError.ILL_FORMED_SHAPES_GRAPH,
      "The effective shapes union violates the SHACL syntax shapes (${syntax.violations.size} violation(s)): $details",
    )
  }
  try {
    val report = validator.validate(resolution.graph, effective)
    return HolonValidation(resolution, names, effective, entailmentRegime, report)
  } catch (error: ShaclValidationException) {
    when {
      error.causes().any { it is UnsupportedShaclFeatureException || it is UnsupportedShaclOperationException } ->
        throw HolonException(HolonError.UNSUPPORTED_CAPABILITY, "Unsupported SHACL feature", error)
      error.causes().any { it is ShapeCompileException } ->
        throw HolonException(HolonError.ILL_FORMED_SHAPES_GRAPH, "The effective shapes union is ill-formed", error)
      else -> throw error // Resource limits or execution failures are not shapes-definition errors.
    }
  }
}

private fun Throwable.causes(): Sequence<Throwable> = generateSequence(this) { it.cause }

private fun Throwable.definitionFailure(): Boolean = causes().any {
  it is ShapeCompileException || it is UnsupportedShaclFeatureException || it is UnsupportedShaclOperationException
}

/** Cached default native SHACL validator so the bundled SHACL-for-SHACL shapes graph stays compiled across calls. */
private object HolonValidators {
  val default: ShaclValidator by lazy {
    ShaclValidation.validator(ValidationConfig(
      providerId = "kastor",
      dataset = DatasetValidationConfig(discoverShapesGraphFromData = false),
      imports = ImportConfig(resolveOwlImports = false),
    ))
  }
}

/** Bundled W3C SHACL-for-SHACL; no network resolution or automatic imports. */
private object HolonShapeSyntax {
  val graph: RdfGraph by lazy {
    val text = checkNotNull(HolonContext::class.java.getResourceAsStream("shacl-shacl.ttl")) {
      "Bundled SHACL syntax graph is missing"
    }.bufferedReader(Charsets.UTF_8).use { it.readText() }
    try {
      Rdf.parse(text, RdfFormat.TURTLE).snapshot()
    } catch (error: RdfFormatException) {
      throw HolonException(HolonError.ILL_FORMED_SHAPES_GRAPH, "The bundled SHACL syntax shapes could not be parsed", error)
    }
  }
}
