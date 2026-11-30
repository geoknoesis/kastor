// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

public interface EmbeddingModel {
    public val name: String
    public val dimension: Int
    public val maxTokens: Int

    /** Short label for enrichment provenance (`oqsh:tokenizer`), e.g. HuggingFace model id. */
    public val tokenizerDescription: String

    /**
     * Embeds a batch of strings. Implementations must be thread-safe
     * or document that they are not.
     */
    @Throws(InterruptedException::class)
    public fun embed(texts: List<String>): List<FloatArray>
}
