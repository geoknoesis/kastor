// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

/**
 * Factory object for creating reasoners and accessing reasoning capabilities.
 * This is the main entry point for the Kastor reasoning framework.
 */
public object RdfReasoning {
    
    /**
     * Create a reasoner with the given configuration.
     */
    @JvmStatic
    public fun reasoner(config: ReasonerConfig): RdfReasoner {
        return ReasonerRegistry.createReasoner(config)
    }
    
    /**
     * Create a reasoner by type.
     */
    @JvmStatic
    public fun reasoner(type: ReasonerType): RdfReasoner {
        return ReasonerRegistry.createReasoner(type)
    }
    
    /**
     * Get available reasoner providers.
     */
    @JvmStatic
    public fun reasonerProviders(): List<RdfReasonerProvider> {
        return ReasonerRegistry.getProviders()
    }
    
    /**
     * Get supported reasoner types.
     */
    @JvmStatic
    public fun supportedReasonerTypes(): List<ReasonerType> {
        return ReasonerRegistry.getSupportedTypes()
    }
    
    /**
     * Check if a reasoner type is supported.
     */
    @JvmStatic
    public fun isSupported(type: ReasonerType): Boolean {
        return ReasonerRegistry.isSupported(type)
    }
}









