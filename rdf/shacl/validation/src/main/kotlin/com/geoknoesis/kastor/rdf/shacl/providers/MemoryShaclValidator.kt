// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.shacl.providers

import com.geoknoesis.kastor.rdf.shacl.ShaclValidationException
import com.geoknoesis.kastor.rdf.shacl.ShaclValidator
import com.geoknoesis.kastor.rdf.shacl.ShaclValidatorProvider
import com.geoknoesis.kastor.rdf.shacl.ShapeCacheControl
import com.geoknoesis.kastor.rdf.shacl.ValidationConfig
import com.geoknoesis.kastor.rdf.shacl.ValidationProfile
import com.geoknoesis.kastor.rdf.shacl.ValidatorCapabilities

private const val MEMORY_DEPRECATION =
    "The \"memory\" SHACL provider is an alias of the Kastor native engine (provider id \"kastor\"); use " +
        "NativeShaclValidatorProvider / ValidationConfig(providerId = \"kastor\") or leave providerId unset."

/**
 * Legacy `memory` provider id, kept so that `ValidationConfig(providerId = "memory")` and existing service
 * registrations keep working. It is an **alias of the Kastor native engine**: validators, capabilities and supported
 * profiles are those of [NativeShaclValidatorProvider].
 *
 * Before, this provider was a separate stub that ignored targets (every subject was validated against every shape),
 * understood only `sh:minCount`, `sh:maxCount`, `sh:datatype` and `sh:class`, and reported any shape list as valid
 * while claiming SHACL Core support. Validation through it now has native semantics; in particular
 * `validate(graph, List<ShaclShape>)` and `validateConstraints` throw
 * [com.geoknoesis.kastor.rdf.shacl.UnsupportedShaclOperationException] (a [ShaclValidationException]) for non-empty
 * lists instead of returning a conforming report, and `parallelValidation = true` / `streamingMode = true` are
 * rejected with the same exception when the validator is created, exactly as the native engine rejects them.
 *
 * The registry never prefers it over the native provider, and it is not a "bridge" for
 * [com.geoknoesis.kastor.rdf.shacl.EnginePreference.BRIDGE_FIRST].
 */
@Deprecated(MEMORY_DEPRECATION, ReplaceWith("NativeShaclValidatorProvider()"))
public class MemoryShaclValidatorProvider : ShaclValidatorProvider {

    private val native = NativeShaclValidatorProvider()

    /** Always below the native provider (`kastor`, priority 100). */
    public override fun priority(): Int = -100

    public override fun getType(): String = "memory"

    public override val name: String = "Memory SHACL Validator"

    public override val version: String = "1.0.0"

    @Suppress("DEPRECATION")
    public override fun createValidator(config: ValidationConfig): ShaclValidator = MemoryShaclValidator(config)

    /** The capabilities of the native engine this provider delegates to. */
    public override fun getCapabilities(): ValidatorCapabilities = native.getCapabilities()

    public override fun getSupportedProfiles(): List<ValidationProfile> = native.getSupportedProfiles()

    public override fun isSupported(profile: ValidationProfile): Boolean = native.isSupported(profile)
}

/**
 * Legacy validator class of the `memory` provider: every call is delegated to the Kastor native engine (see
 * [MemoryShaclValidatorProvider] for what changed).
 */
@Deprecated(MEMORY_DEPRECATION)
public class MemoryShaclValidator private constructor(private val native: NativeShaclValidator) :
    ShaclValidator by native, ShapeCacheControl by native {

    public constructor(config: ValidationConfig) : this(NativeShaclValidator(config))
}

/**
 * Legacy validation exception of the former memory validator. Nothing throws it any more; catch
 * [ShaclValidationException] instead.
 */
@Deprecated("No longer thrown; catch ShaclValidationException.", ReplaceWith("ShaclValidationException"))
public class ValidationException(message: String, cause: Throwable? = null) :
    ShaclValidationException(message, cause)
