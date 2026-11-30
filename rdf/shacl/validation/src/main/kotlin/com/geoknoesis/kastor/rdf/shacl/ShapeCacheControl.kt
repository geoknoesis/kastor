// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl

/** Optional cache management exposed by the native validator. Counts are cumulative until cleared. */
public interface ShapeCacheControl {
    public val cacheStatistics: ShapeCacheStatistics
    public fun clearCache()
}

public class ShapeCacheStatistics(
    public val entries: Int,
    public val versionTags: Int,
    public val hits: Long,
    public val misses: Long,
    public val evictions: Long,
) {
    public fun copy(
        entries: Int = this.entries,
        versionTags: Int = this.versionTags,
        hits: Long = this.hits,
        misses: Long = this.misses,
        evictions: Long = this.evictions,
    ): ShapeCacheStatistics = ShapeCacheStatistics(entries = entries, versionTags = versionTags, hits = hits, misses = misses, evictions = evictions)

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ShapeCacheStatistics &&
                entries == other.entries &&
                versionTags == other.versionTags &&
                hits == other.hits &&
                misses == other.misses &&
                evictions == other.evictions
            )

    public override fun hashCode(): Int = java.util.Objects.hash(entries, versionTags, hits, misses, evictions)

    public override fun toString(): String =
        "ShapeCacheStatistics(entries=$entries, versionTags=$versionTags, hits=$hits, misses=$misses, evictions=$evictions)"
}
