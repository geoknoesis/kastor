// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * XSD (XML Schema Definition) datatype constants.
 * Provides commonly used XSD datatype IRIs for RDF literals.
 */
public object XSD : Vocabulary {
    public override val namespace: String = "http://www.w3.org/2001/XMLSchema#"
    public override val prefix: String = "xsd"
    
    // Basic datatypes
    public val string: Iri by lazy { term("string") }
    public val integer: Iri by lazy { term("integer") }
    public val decimal: Iri by lazy { term("decimal") }
    public val double: Iri by lazy { term("double") }
    public val float: Iri by lazy { term("float") }
    public val boolean: Iri by lazy { term("boolean") }
    
    // Date and time datatypes
    public val date: Iri by lazy { term("date") }
    public val time: Iri by lazy { term("time") }
    public val dateTime: Iri by lazy { term("dateTime") }
    public val dateTimeStamp: Iri by lazy { term("dateTimeStamp") }
    public val gYear: Iri by lazy { term("gYear") }
    public val gYearMonth: Iri by lazy { term("gYearMonth") }
    
    // Binary datatypes
    public val base64Binary: Iri by lazy { term("base64Binary") }
    
    // Numeric datatypes
    public val long: Iri by lazy { term("long") }
    public val int: Iri by lazy { term("int") }
    public val short: Iri by lazy { term("short") }
    public val byte: Iri by lazy { term("byte") }
    public val unsignedLong: Iri by lazy { term("unsignedLong") }
    public val unsignedInt: Iri by lazy { term("unsignedInt") }
    public val unsignedShort: Iri by lazy { term("unsignedShort") }
    public val unsignedByte: Iri by lazy { term("unsignedByte") }
    public val positiveInteger: Iri by lazy { term("positiveInteger") }
    public val nonNegativeInteger: Iri by lazy { term("nonNegativeInteger") }
    public val negativeInteger: Iri by lazy { term("negativeInteger") }
    public val nonPositiveInteger: Iri by lazy { term("nonPositiveInteger") }
    
    // String datatypes
    public val normalizedString: Iri by lazy { term("normalizedString") }
    public val token: Iri by lazy { term("token") }
    public val language: Iri by lazy { term("language") }
    public val Name: Iri by lazy { term("Name") }
    public val NCName: Iri by lazy { term("NCName") }
    public val ID: Iri by lazy { term("ID") }
    public val IDREF: Iri by lazy { term("IDREF") }
    public val IDREFS: Iri by lazy { term("IDREFS") }
    public val ENTITY: Iri by lazy { term("ENTITY") }
    public val ENTITIES: Iri by lazy { term("ENTITIES") }
    public val NMTOKEN: Iri by lazy { term("NMTOKEN") }
    public val NMTOKENS: Iri by lazy { term("NMTOKENS") }
    
    // URI datatypes
    public val anyURI: Iri by lazy { term("anyURI") }
    
    // Other datatypes
    public val QName: Iri by lazy { term("QName") }
    public val NOTATION: Iri by lazy { term("NOTATION") }
    public val hexBinary: Iri by lazy { term("hexBinary") }
}









