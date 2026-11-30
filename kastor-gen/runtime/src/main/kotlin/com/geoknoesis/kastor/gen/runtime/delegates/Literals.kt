// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.runtime.delegates

import com.geoknoesis.kastor.gen.runtime.KastorGraphOps
import com.geoknoesis.kastor.gen.runtime.MaterializationPolicy
import com.geoknoesis.kastor.gen.runtime.RdfBacked
import com.geoknoesis.kastor.gen.runtime.XsdLiterals
import com.geoknoesis.kastor.rdf.Iri
import com.geoknoesis.kastor.rdf.Literal
import kotlin.properties.ReadOnlyProperty

private const val XSD_LITERALS = "com.geoknoesis.kastor.gen.runtime.XsdLiterals"
private const val DEFAULTING = "invents a default value when the value is missing instead of throwing MaterializationException"
private const val DROPPING = "silently drops values that cannot be decoded instead of following MaterializationPolicy"

@Deprecated("rdfString $DEFAULTING", ReplaceWith("rdfLiteral(predicate, XsdLiterals::string)", XSD_LITERALS))
public fun rdfString(predicate: Iri): ReadOnlyProperty<RdfBacked, String> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate).map { it.lexical }.firstOrNull() ?: ""
  }

public fun rdfStringOrNull(predicate: Iri): ReadOnlyProperty<RdfBacked, String?> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate).map { it.lexical }.firstOrNull()
  }

public fun rdfStrings(predicate: Iri): ReadOnlyProperty<RdfBacked, List<String>> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate).map { it.lexical }
  }

@Deprecated("rdfInt $DEFAULTING", ReplaceWith("rdfLiteral(predicate, XsdLiterals::int)", XSD_LITERALS))
public fun rdfInt(predicate: Iri): ReadOnlyProperty<RdfBacked, Int> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate)
      .mapNotNull { lexicalInt(it.lexical) }
      .firstOrNull() ?: 0
  }

@Deprecated("rdfIntOrNull $DROPPING", ReplaceWith("rdfLiteralOrNull(predicate, XsdLiterals::int)", XSD_LITERALS))
public fun rdfIntOrNull(predicate: Iri): ReadOnlyProperty<RdfBacked, Int?> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate)
      .mapNotNull { lexicalInt(it.lexical) }
      .firstOrNull()
  }

@Deprecated("rdfInts $DROPPING", ReplaceWith("rdfLiterals(predicate, XsdLiterals::int)", XSD_LITERALS))
public fun rdfInts(predicate: Iri): ReadOnlyProperty<RdfBacked, List<Int>> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate).mapNotNull { lexicalInt(it.lexical) }
  }

@Deprecated("rdfDouble $DEFAULTING", ReplaceWith("rdfLiteral(predicate, XsdLiterals::double)", XSD_LITERALS))
public fun rdfDouble(predicate: Iri): ReadOnlyProperty<RdfBacked, Double> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate)
      .mapNotNull { lexicalDouble(it.lexical) }
      .firstOrNull() ?: 0.0
  }

@Deprecated("rdfDoubleOrNull $DROPPING", ReplaceWith("rdfLiteralOrNull(predicate, XsdLiterals::double)", XSD_LITERALS))
public fun rdfDoubleOrNull(predicate: Iri): ReadOnlyProperty<RdfBacked, Double?> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate)
      .mapNotNull { lexicalDouble(it.lexical) }
      .firstOrNull()
  }

@Deprecated("rdfDoubles $DROPPING", ReplaceWith("rdfLiterals(predicate, XsdLiterals::double)", XSD_LITERALS))
public fun rdfDoubles(predicate: Iri): ReadOnlyProperty<RdfBacked, List<Double>> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate).mapNotNull { lexicalDouble(it.lexical) }
  }

@Deprecated("rdfBoolean $DEFAULTING", ReplaceWith("rdfLiteral(predicate, XsdLiterals::boolean)", XSD_LITERALS))
public fun rdfBoolean(predicate: Iri): ReadOnlyProperty<RdfBacked, Boolean> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate)
      .mapNotNull { XsdLiterals.boolean(it) }
      .firstOrNull() ?: false
  }

@Deprecated("rdfBooleanOrNull $DROPPING", ReplaceWith("rdfLiteralOrNull(predicate, XsdLiterals::boolean)", XSD_LITERALS))
public fun rdfBooleanOrNull(predicate: Iri): ReadOnlyProperty<RdfBacked, Boolean?> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate)
      .mapNotNull { XsdLiterals.boolean(it) }
      .firstOrNull()
  }

@Deprecated("rdfBooleans $DROPPING", ReplaceWith("rdfLiterals(predicate, XsdLiterals::boolean)", XSD_LITERALS))
public fun rdfBooleans(predicate: Iri): ReadOnlyProperty<RdfBacked, List<Boolean>> =
  rdfLazy { ref ->
    KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate).mapNotNull { XsdLiterals.boolean(it) }
  }

/** Decodes every literal of [predicate]; values [decoder] rejects follow [MaterializationPolicy.illTypedValues]. */
private fun <T : Any> decodeAll(ref: RdfBacked, predicate: Iri, decoder: (Literal) -> T?): List<T> =
  KastorGraphOps.getLiteralValues(ref.rdf.graph, ref.rdf.node, predicate).mapNotNull { literal ->
    decoder(literal) ?: MaterializationPolicy.illTyped(literal, "<${predicate.value}>", "a value accepted by its decoder")
  }

/**
 * Required single literal: the first decoded value. Ill-typed values follow [MaterializationPolicy]; no (remaining)
 * value throws [com.geoknoesis.kastor.gen.runtime.MaterializationException].
 */
public fun <T : Any> rdfLiteral(predicate: Iri, decoder: (Literal) -> T?): ReadOnlyProperty<RdfBacked, T> =
  rdfLazy { ref ->
    decodeAll(ref, predicate, decoder).firstOrNull() ?: MaterializationPolicy.missingRequired("<${predicate.value}>")
  }

/** Optional single literal: the first decoded value or `null`. Ill-typed values follow [MaterializationPolicy]. */
public fun <T : Any> rdfLiteralOrNull(predicate: Iri, decoder: (Literal) -> T?): ReadOnlyProperty<RdfBacked, T?> =
  rdfLazy { ref -> decodeAll(ref, predicate, decoder).firstOrNull() }

/** All decoded literals. Ill-typed values follow [MaterializationPolicy]. */
public fun <T : Any> rdfLiterals(predicate: Iri, decoder: (Literal) -> T?): ReadOnlyProperty<RdfBacked, List<T>> =
  rdfLazy { ref -> decodeAll(ref, predicate, decoder) }

/** The `Int` an integer lexical form (XSD white space collapsed) denotes, by the shared XSD parser of `:rdf:core`. */
private fun lexicalInt(lexical: String): Int? =
  com.geoknoesis.kastor.rdf.xsd.XsdNumbers.parseInteger(com.geoknoesis.kastor.rdf.xsd.XsdNumbers.trimXmlWhitespace(lexical))?.toIntOrNull()

/** The `Double` an `xsd:double` lexical form denotes (`INF`, `NaN` included; not Java's `Infinity` or `1d`). */
private fun lexicalDouble(lexical: String): Double? =
  com.geoknoesis.kastor.rdf.xsd.XsdNumbers.parseFloating(com.geoknoesis.kastor.rdf.xsd.XsdNumbers.trimXmlWhitespace(lexical))?.toDouble()
