// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/** RDF-H 0.8 community-draft vocabulary. Administrative relations do not imply domain parthood. */
public object RDFH : Vocabulary {
  public override val namespace: String = "https://w3id.org/rdf-h#"
  public override val prefix: String = "h"

  public val Holon: Iri by lazy { term("Holon") }
  /** Legacy registration type; carries no completeness or closed-world guarantee. */
  public val CompleteHolon: Iri by lazy { term("CompleteHolon") }
  public val inHolon: Iri by lazy { term("inHolon") }
  public val contentGraph: Iri by lazy { term("contentGraph") }
  public val parentHolon: Iri by lazy { term("parentHolon") }
  public val imports: Iri by lazy { term("imports") }
  public val importsShapes: Iri by lazy { term("importsShapes") }
  public val AssertedBaseTripleShape: Iri by lazy { term("AssertedBaseTripleShape") }
  public val HolonIntegrityShape: Iri by lazy { term("HolonIntegrityShape") }
  public val ReifierMembershipShape: Iri by lazy { term("ReifierMembershipShape") }
  public val ContentGraphMappingShape: Iri by lazy { term("ContentGraphMappingShape") }
  public val CompositionHierarchyShape: Iri by lazy { term("CompositionHierarchyShape") }
}
