// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import com.geoknoesis.kastor.ontoquality.QualityFinding

/**
 * Stable SHA-256 key for joining LLM explanations to a [QualityFinding].
 *
 * Encoding version 2 uses typed, length-framed UTF-16 fields. Keys from the earlier encoding must be
 * regenerated from findings; previously saved explanations cannot be joined using their old keys.
 *
 * The digest is derived from finding content (severity, message, shape, focus, paths, pitfall metadata,
 * constraint type, violation codes; a literal value with its datatype and language), **not** from row position in [com.geoknoesis.kastor.ontoquality.QualityReport.findings],
 * so importance-based reordering does not change refs.
 *
 * Blank nodes are keyed by [QualityFinding.blankNodeKeys] (a hash of the structure and the owner chain of the node,
 * unique within the asserted graph, set by [com.geoknoesis.kastor.ontoquality.QualityChecker]), so refs of findings on
 * e.g. `owl:Restriction` nodes do not change when the same file is parsed again or a reasoner is switched on, and two
 * blank nodes never share a ref. Blank-node references (`_:label`) that a message interpolates are replaced by the
 * same keys ([QualityFinding.stableMessage]). Without a key the parser label of a focus node or value is used, which
 * is stable only within one parse. Blank nodes of a result path belong to the shapes graph: they are keyed on that
 * graph, and without a key they are written as `_:` only, like anonymous shapes, whose blank-node label is left out
 * for the same reason.
 */
@JvmInline
public value class FindingRef(public val hexSha256: String) {
    init {
        require(HEX_SHA256.matches(hexSha256)) {
            "FindingRef must be a 64-character lowercase hexadecimal SHA-256 digest"
        }
    }

    public companion object {
        private val HEX_SHA256 = Regex("^[0-9a-f]{64}$")

        /** Validates and constructs a [FindingRef] from a 64-character hexadecimal SHA-256 string (normalized to lowercase). */
        public fun of(hexSha256: String): FindingRef = FindingRef(hexSha256.trim().lowercase())

        /** Java-callable static factory returning a boxed [FindingRef]; Kotlin callers use [of]. */
        @JvmStatic
        @JvmName("of")
        public fun ofBoxed(hexSha256: String): FindingRef? = of(hexSha256)

        public fun from(finding: QualityFinding): FindingRef = FindingRef(FindingIdentityEncoding.digest(finding))

        /** Java-callable static factory returning a boxed [FindingRef]; Kotlin callers use [from]. */
        @JvmStatic
        @JvmName("from")
        public fun fromBoxed(finding: QualityFinding): FindingRef? = from(finding)

        /** Retained for API compatibility; refs are independent of report order. */
        public fun from(finding: QualityFinding, @Suppress("UNUSED_PARAMETER") reportOrderIndex: Int): FindingRef = from(finding)
    }
}
