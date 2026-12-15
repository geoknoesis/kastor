// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdfb

import com.geoknoesis.kastor.rdf.Iri
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Immutable RDF-B 1.2 vocabulary preset mapping compact integer IDs to fixed [Iri] terms.
 *
 * The built-in [W3C_CORE_V1] table (`preset_id = 0x0001`) contains 256 commonly used W3C/Semantic Web
 * vocabulary IRIs and matches Kastor/rdfast's frozen binary preset table (`rdfast::rdfb::preset::W3C_CORE_PRESET_V1`).
 * Note: RDF-B is a Geoknoesis/Kastor binary format specification (not a W3C Recommendation).
 */
public class RdfbPreset private constructor(
    public val id: Int,
    public val iri: String,
    public val entries: List<Iri>,
    sha256Bytes: ByteArray
) {
    private val sha256Internal: ByteArray = sha256Bytes.copyOf()
    private val lookupMap: HashMap<String, Int> = HashMap<String, Int>(entries.size * 2).also { map ->
        for (i in entries.indices) {
            map.putIfAbsent(entries[i].value, i)
        }
    }

    /** Canonical SHA-256 fingerprint over ordered preset IRIs (`"$iri\n"` per entry). */
    public val sha256: ByteArray get() = sha256Internal.copyOf()

    /** Number of IRIs in this preset. */
    public val size: Int get() = entries.size

    /** Returns the [Iri] at [index], or `null` if out of bounds. */
    public fun getOrNull(index: Int): Iri? = entries.getOrNull(index)

    /** Looks up an [Iri] string in O(1) time, returning its preset ID or `null`. */
    public fun lookup(iriValue: String): Int? = lookupMap[iriValue]

    /** Looks up an [Iri] in O(1) time, returning its preset ID or `null`. */
    public fun lookup(iri: Iri): Int? = lookupMap[iri.value]

    internal fun sha256Equals(other: ByteArray): Boolean = sha256Internal.contentEquals(other)

    public companion object {
        /** Preset ID `0x0000`: no external preset (100% self-contained). */
        public const val PRESET_NONE: Int = 0x0000

        /** Preset ID `0x0001`: frozen W3C Core Vocabulary Preset v1 (256 immutable IRIs). */
        public const val PRESET_W3C_CORE_V1: Int = 0x0001

        /** First preset ID (`0x8000`) reserved for offline domain presets verified by TLV `0x0003`. */
        public const val PRESET_DOMAIN_START: Int = 0x8000

        /** Empty preset (`preset_id = 0x0000`). */
        public val NONE: RdfbPreset = of(PRESET_NONE, "", emptyList())

        /** Built-in frozen Core Vocabulary Preset v1 (`preset_id = 0x0001`, 256 IRIs). */
        public val W3C_CORE_V1: RdfbPreset by lazy {
            of(
                PRESET_W3C_CORE_V1,
                "https://kastor.geoknoesis.com/ns/rdfb/preset/core-v1",
                W3C_CORE_V1_IRIS.map { Iri(it) }
            )
        }

        /** Constructs a preset (for custom domain presets use `id in 0x8000..0xFFFF`). */
        public fun of(id: Int, iri: String, entries: List<Iri>): RdfbPreset {
            require(id in 0..0xFFFF) { "Preset ID must fit in uint16 (0..65535), got $id" }
            return RdfbPreset(id, iri, entries.toList(), computeSha256(entries))
        }

        private fun computeSha256(entries: List<Iri>): ByteArray {
            val md = MessageDigest.getInstance("SHA-256")
            val nl = byteArrayOf('\n'.code.toByte())
            for (e in entries) {
                md.update(e.value.toByteArray(StandardCharsets.UTF_8))
                md.update(nl)
            }
            return md.digest()
        }

        private val W3C_CORE_V1_IRIS: List<String> = listOf(
            // --- 0..16: RDF 1.2 & RDFS ---
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#type",             // 0
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#first",            // 1
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#rest",             // 2
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#nil",              // 3
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#reifies",          // 4
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString",       // 5
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#dirLangString",    // 6
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#Property",         // 7
            "http://www.w3.org/2000/01/rdf-schema#label",                  // 8
            "http://www.w3.org/2000/01/rdf-schema#comment",                // 9
            "http://www.w3.org/2000/01/rdf-schema#subClassOf",             // 10
            "http://www.w3.org/2000/01/rdf-schema#subPropertyOf",          // 11
            "http://www.w3.org/2000/01/rdf-schema#domain",                 // 12
            "http://www.w3.org/2000/01/rdf-schema#range",                  // 13
            "http://www.w3.org/2000/01/rdf-schema#seeAlso",                // 14
            "http://www.w3.org/2000/01/rdf-schema#isDefinedBy",            // 15
            // --- 16..48: XSD 1.1 ---
            "http://www.w3.org/2001/XMLSchema#string",                     // 16
            "http://www.w3.org/2001/XMLSchema#boolean",                    // 17
            "http://www.w3.org/2001/XMLSchema#integer",                    // 18
            "http://www.w3.org/2001/XMLSchema#decimal",                    // 19
            "http://www.w3.org/2001/XMLSchema#double",                     // 20
            "http://www.w3.org/2001/XMLSchema#float",                      // 21
            "http://www.w3.org/2001/XMLSchema#dateTime",                   // 22
            "http://www.w3.org/2001/XMLSchema#date",                       // 23
            "http://www.w3.org/2001/XMLSchema#time",                       // 24
            "http://www.w3.org/2001/XMLSchema#hexBinary",                  // 25
            "http://www.w3.org/2001/XMLSchema#base64Binary",               // 26
            "http://www.w3.org/2001/XMLSchema#anyURI",                     // 27
            "http://www.w3.org/2001/XMLSchema#long",                       // 28
            "http://www.w3.org/2001/XMLSchema#int",                        // 29
            "http://www.w3.org/2001/XMLSchema#short",                      // 30
            "http://www.w3.org/2001/XMLSchema#byte",                       // 31
            "http://www.w3.org/2001/XMLSchema#nonNegativeInteger",         // 32
            "http://www.w3.org/2001/XMLSchema#positiveInteger",            // 33
            "http://www.w3.org/2001/XMLSchema#unsignedLong",               // 34
            "http://www.w3.org/2001/XMLSchema#unsignedInt",                // 35
            "http://www.w3.org/2001/XMLSchema#unsignedShort",              // 36
            "http://www.w3.org/2001/XMLSchema#unsignedByte",               // 37
            "http://www.w3.org/2001/XMLSchema#dateTimeStamp",              // 38
            "http://www.w3.org/2001/XMLSchema#duration",                   // 39
            "http://www.w3.org/2001/XMLSchema#dayTimeDuration",            // 40
            "http://www.w3.org/2001/XMLSchema#yearMonthDuration",          // 41
            "http://www.w3.org/2001/XMLSchema#gYear",                      // 42
            "http://www.w3.org/2001/XMLSchema#gYearMonth",                 // 43
            "http://www.w3.org/2001/XMLSchema#language",                   // 44
            "http://www.w3.org/2001/XMLSchema#token",                      // 45
            "http://www.w3.org/2001/XMLSchema#normalizedString",           // 46
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#JSON",             // 47
            // --- 48..96: OWL 2 + RDF/RDFS extras ---
            "http://www.w3.org/2002/07/owl#Class",                         // 48
            "http://www.w3.org/2002/07/owl#ObjectProperty",                // 49
            "http://www.w3.org/2002/07/owl#DatatypeProperty",              // 50
            "http://www.w3.org/2002/07/owl#AnnotationProperty",            // 51
            "http://www.w3.org/2002/07/owl#NamedIndividual",               // 52
            "http://www.w3.org/2002/07/owl#Ontology",                      // 53
            "http://www.w3.org/2002/07/owl#imports",                       // 54
            "http://www.w3.org/2002/07/owl#versionIRI",                    // 55
            "http://www.w3.org/2002/07/owl#versionInfo",                   // 56
            "http://www.w3.org/2002/07/owl#priorVersion",                  // 57
            "http://www.w3.org/2002/07/owl#deprecated",                    // 58
            "http://www.w3.org/2002/07/owl#Thing",                         // 59
            "http://www.w3.org/2002/07/owl#Nothing",                       // 60
            "http://www.w3.org/2002/07/owl#sameAs",                        // 61
            "http://www.w3.org/2002/07/owl#differentFrom",                 // 62
            "http://www.w3.org/2002/07/owl#equivalentClass",               // 63
            "http://www.w3.org/2002/07/owl#equivalentProperty",            // 64
            "http://www.w3.org/2002/07/owl#inverseOf",                     // 65
            "http://www.w3.org/2002/07/owl#disjointWith",                  // 66
            "http://www.w3.org/2002/07/owl#Restriction",                   // 67
            "http://www.w3.org/2002/07/owl#onProperty",                    // 68
            "http://www.w3.org/2002/07/owl#someValuesFrom",                // 69
            "http://www.w3.org/2002/07/owl#allValuesFrom",                 // 70
            "http://www.w3.org/2002/07/owl#hasValue",                      // 71
            "http://www.w3.org/2002/07/owl#cardinality",                   // 72
            "http://www.w3.org/2002/07/owl#minCardinality",                // 73
            "http://www.w3.org/2002/07/owl#maxCardinality",                // 74
            "http://www.w3.org/2002/07/owl#qualifiedCardinality",          // 75
            "http://www.w3.org/2002/07/owl#onClass",                       // 76
            "http://www.w3.org/2002/07/owl#onDataRange",                   // 77
            "http://www.w3.org/2002/07/owl#unionOf",                       // 78
            "http://www.w3.org/2002/07/owl#intersectionOf",                // 79
            "http://www.w3.org/2002/07/owl#complementOf",                  // 80
            "http://www.w3.org/2002/07/owl#oneOf",                         // 81
            "http://www.w3.org/2002/07/owl#FunctionalProperty",            // 82
            "http://www.w3.org/2002/07/owl#InverseFunctionalProperty",     // 83
            "http://www.w3.org/2002/07/owl#TransitiveProperty",            // 84
            "http://www.w3.org/2002/07/owl#SymmetricProperty",             // 85
            "http://www.w3.org/2002/07/owl#AsymmetricProperty",            // 86
            "http://www.w3.org/2002/07/owl#ReflexiveProperty",             // 87
            "http://www.w3.org/2002/07/owl#IrreflexiveProperty",           // 88
            "http://www.w3.org/2000/01/rdf-schema#Resource",               // 89
            "http://www.w3.org/2000/01/rdf-schema#Class",                  // 90
            "http://www.w3.org/2000/01/rdf-schema#Literal",                // 91
            "http://www.w3.org/2000/01/rdf-schema#Datatype",               // 92
            "http://www.w3.org/2000/01/rdf-schema#member",                 // 93
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#List",             // 94
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#value",            // 95
            // --- 96..160: SHACL 1.0 / 1.2 ---
            "http://www.w3.org/ns/shacl#NodeShape",                        // 96
            "http://www.w3.org/ns/shacl#PropertyShape",                    // 97
            "http://www.w3.org/ns/shacl#targetClass",                      // 98
            "http://www.w3.org/ns/shacl#targetNode",                       // 99
            "http://www.w3.org/ns/shacl#targetSubjectsOf",                 // 100
            "http://www.w3.org/ns/shacl#targetObjectsOf",                  // 101
            "http://www.w3.org/ns/shacl#property",                         // 102
            "http://www.w3.org/ns/shacl#path",                             // 103
            "http://www.w3.org/ns/shacl#inversePath",                      // 104
            "http://www.w3.org/ns/shacl#alternativePath",                  // 105
            "http://www.w3.org/ns/shacl#zeroOrMorePath",                   // 106
            "http://www.w3.org/ns/shacl#oneOrMorePath",                    // 107
            "http://www.w3.org/ns/shacl#zeroOrOnePath",                    // 108
            "http://www.w3.org/ns/shacl#datatype",                         // 109
            "http://www.w3.org/ns/shacl#class",                            // 110
            "http://www.w3.org/ns/shacl#nodeKind",                         // 111
            "http://www.w3.org/ns/shacl#IRI",                              // 112
            "http://www.w3.org/ns/shacl#Literal",                          // 113
            "http://www.w3.org/ns/shacl#BlankNode",                        // 114
            "http://www.w3.org/ns/shacl#BlankNodeOrIRI",                   // 115
            "http://www.w3.org/ns/shacl#BlankNodeOrLiteral",               // 116
            "http://www.w3.org/ns/shacl#IRIOrLiteral",                     // 117
            "http://www.w3.org/ns/shacl#minCount",                         // 118
            "http://www.w3.org/ns/shacl#maxCount",                         // 119
            "http://www.w3.org/ns/shacl#minExclusive",                     // 120
            "http://www.w3.org/ns/shacl#minInclusive",                     // 121
            "http://www.w3.org/ns/shacl#maxExclusive",                     // 122
            "http://www.w3.org/ns/shacl#maxInclusive",                     // 123
            "http://www.w3.org/ns/shacl#minLength",                        // 124
            "http://www.w3.org/ns/shacl#maxLength",                        // 125
            "http://www.w3.org/ns/shacl#pattern",                          // 126
            "http://www.w3.org/ns/shacl#flags",                            // 127
            "http://www.w3.org/ns/shacl#languageIn",                       // 128
            "http://www.w3.org/ns/shacl#uniqueLang",                       // 129
            "http://www.w3.org/ns/shacl#equals",                           // 130
            "http://www.w3.org/ns/shacl#disjoint",                         // 131
            "http://www.w3.org/ns/shacl#lessThan",                         // 132
            "http://www.w3.org/ns/shacl#lessThanOrEquals",                 // 133
            "http://www.w3.org/ns/shacl#not",                              // 134
            "http://www.w3.org/ns/shacl#and",                              // 135
            "http://www.w3.org/ns/shacl#or",                               // 136
            "http://www.w3.org/ns/shacl#xone",                             // 137
            "http://www.w3.org/ns/shacl#node",                             // 138
            "http://www.w3.org/ns/shacl#qualifiedValueShape",              // 139
            "http://www.w3.org/ns/shacl#qualifiedMinCount",                // 140
            "http://www.w3.org/ns/shacl#qualifiedMaxCount",                // 141
            "http://www.w3.org/ns/shacl#closed",                           // 142
            "http://www.w3.org/ns/shacl#ignoredProperties",                // 143
            "http://www.w3.org/ns/shacl#hasValue",                         // 144
            "http://www.w3.org/ns/shacl#in",                               // 145
            "http://www.w3.org/ns/shacl#severity",                         // 146
            "http://www.w3.org/ns/shacl#Violation",                        // 147
            "http://www.w3.org/ns/shacl#Warning",                          // 148
            "http://www.w3.org/ns/shacl#Info",                             // 149
            "http://www.w3.org/ns/shacl#message",                          // 150
            "http://www.w3.org/ns/shacl#name",                             // 151
            "http://www.w3.org/ns/shacl#description",                      // 152
            "http://www.w3.org/ns/shacl#order",                            // 153
            "http://www.w3.org/ns/shacl#group",                            // 154
            "http://www.w3.org/ns/shacl#sparql",                           // 155
            "http://www.w3.org/ns/shacl#select",                           // 156
            "http://www.w3.org/ns/shacl#prefixes",                         // 157
            "http://www.w3.org/ns/shacl#declare",                          // 158
            "http://www.w3.org/ns/shacl#deactivated",                      // 159
            // --- 160..192: SKOS & Dublin Core Terms ---
            "http://www.w3.org/2004/02/skos/core#Concept",                 // 160
            "http://www.w3.org/2004/02/skos/core#ConceptScheme",           // 161
            "http://www.w3.org/2004/02/skos/core#Collection",              // 162
            "http://www.w3.org/2004/02/skos/core#inScheme",                // 163
            "http://www.w3.org/2004/02/skos/core#hasTopConcept",           // 164
            "http://www.w3.org/2004/02/skos/core#topConceptOf",            // 165
            "http://www.w3.org/2004/02/skos/core#prefLabel",               // 166
            "http://www.w3.org/2004/02/skos/core#altLabel",                // 167
            "http://www.w3.org/2004/02/skos/core#hiddenLabel",             // 168
            "http://www.w3.org/2004/02/skos/core#notation",                // 169
            "http://www.w3.org/2004/02/skos/core#definition",              // 170
            "http://www.w3.org/2004/02/skos/core#note",                    // 171
            "http://www.w3.org/2004/02/skos/core#scopeNote",               // 172
            "http://www.w3.org/2004/02/skos/core#broader",                 // 173
            "http://www.w3.org/2004/02/skos/core#narrower",                // 174
            "http://www.w3.org/2004/02/skos/core#related",                 // 175
            "http://www.w3.org/2004/02/skos/core#exactMatch",              // 176
            "http://www.w3.org/2004/02/skos/core#closeMatch",              // 177
            "http://purl.org/dc/terms/title",                              // 178
            "http://purl.org/dc/terms/description",                        // 179
            "http://purl.org/dc/terms/identifier",                         // 180
            "http://purl.org/dc/terms/creator",                            // 181
            "http://purl.org/dc/terms/contributor",                        // 182
            "http://purl.org/dc/terms/publisher",                          // 183
            "http://purl.org/dc/terms/created",                            // 184
            "http://purl.org/dc/terms/modified",                           // 185
            "http://purl.org/dc/terms/issued",                             // 186
            "http://purl.org/dc/terms/license",                            // 187
            "http://purl.org/dc/terms/rights",                             // 188
            "http://purl.org/dc/terms/language",                           // 189
            "http://purl.org/dc/terms/spatial",                            // 190
            "http://purl.org/dc/terms/conformsTo",                         // 191
            // --- 192..256: PROV-O, SOSA, GeoSPARQL, DCAT, VoID, FOAF, Schema.org ---
            "http://www.w3.org/ns/prov#Entity",                            // 192
            "http://www.w3.org/ns/prov#Activity",                          // 193
            "http://www.w3.org/ns/prov#Agent",                             // 194
            "http://www.w3.org/ns/prov#wasGeneratedBy",                    // 195
            "http://www.w3.org/ns/prov#wasDerivedFrom",                    // 196
            "http://www.w3.org/ns/prov#wasAttributedTo",                   // 197
            "http://www.w3.org/ns/prov#used",                              // 198
            "http://www.w3.org/ns/prov#wasAssociatedWith",                 // 199
            "http://www.w3.org/ns/prov#startedAtTime",                     // 200
            "http://www.w3.org/ns/prov#endedAtTime",                       // 201
            "http://www.w3.org/ns/prov#generatedAtTime",                   // 202
            "http://www.w3.org/ns/sosa/Observation",                       // 203
            "http://www.w3.org/ns/sosa/FeatureOfInterest",                 // 204
            "http://www.w3.org/ns/sosa/Sensor",                            // 205
            "http://www.w3.org/ns/sosa/observedProperty",                  // 206
            "http://www.w3.org/ns/sosa/hasSimpleResult",                   // 207
            "http://www.w3.org/ns/sosa/resultTime",                        // 208
            "http://www.opengis.net/ont/geosparql#Feature",                // 209
            "http://www.opengis.net/ont/geosparql#Geometry",               // 210
            "http://www.opengis.net/ont/geosparql#SpatialObject",          // 211
            "http://www.opengis.net/ont/geosparql#hasGeometry",            // 212
            "http://www.opengis.net/ont/geosparql#hasDefaultGeometry",     // 213
            "http://www.opengis.net/ont/geosparql#asWKT",                  // 214
            "http://www.opengis.net/ont/geosparql#asGeoJSON",              // 215
            "http://www.opengis.net/ont/geosparql#wktLiteral",             // 216
            "http://www.opengis.net/ont/geosparql#geoJSONLiteral",         // 217
            "http://www.w3.org/ns/dcat#Catalog",                           // 218
            "http://www.w3.org/ns/dcat#Dataset",                           // 219
            "http://www.w3.org/ns/dcat#Distribution",                      // 220
            "http://www.w3.org/ns/dcat#DataService",                       // 221
            "http://www.w3.org/ns/dcat#dataset",                           // 222
            "http://www.w3.org/ns/dcat#distribution",                      // 223
            "http://www.w3.org/ns/dcat#downloadURL",                       // 224
            "http://www.w3.org/ns/dcat#accessURL",                         // 225
            "http://www.w3.org/ns/dcat#mediaType",                         // 226
            "http://www.w3.org/ns/dcat#keyword",                           // 227
            "http://www.w3.org/ns/dcat#theme",                             // 228
            "http://rdfs.org/ns/void#Dataset",                             // 229
            "http://rdfs.org/ns/void#triples",                             // 230
            "http://rdfs.org/ns/void#entities",                            // 231
            "http://rdfs.org/ns/void#properties",                          // 232
            "http://rdfs.org/ns/void#classes",                             // 233
            "http://xmlns.com/foaf/0.1/Person",                            // 234
            "http://xmlns.com/foaf/0.1/Agent",                             // 235
            "http://xmlns.com/foaf/0.1/Organization",                      // 236
            "http://xmlns.com/foaf/0.1/Document",                          // 237
            "http://xmlns.com/foaf/0.1/name",                              // 238
            "http://xmlns.com/foaf/0.1/knows",                             // 239
            "http://xmlns.com/foaf/0.1/mbox",                              // 240
            "http://xmlns.com/foaf/0.1/homepage",                          // 241
            "http://xmlns.com/foaf/0.1/age",                               // 242
            "https://schema.org/Thing",                                    // 243
            "https://schema.org/Person",                                   // 244
            "https://schema.org/Organization",                             // 245
            "https://schema.org/Dataset",                                  // 246
            "https://schema.org/name",                                     // 247
            "https://schema.org/description",                              // 248
            "https://schema.org/url",                                      // 249
            "https://schema.org/identifier",                               // 250
            "http://www.w3.org/ns/odrl/2/Policy",                          // 251
            "http://www.w3.org/ns/odrl/2/permission",                      // 252
            "http://www.w3.org/ns/odrl/2/prohibition",                     // 253
            "http://www.w3.org/ns/odrl/2/duty",                            // 254
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#HTML",             // 255
        )
    }
}
