// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.reasoning

import com.geoknoesis.kastor.rdf.RdfErrorCode
import com.geoknoesis.kastor.rdf.RdfExtensionException

/**
 * Base exception for reasoning failures.
 *
 * Extends [RdfExtensionException] so callers catching [com.geoknoesis.kastor.rdf.RdfException]
 * observe reasoning failures alongside core RDF failures.
 */
public open class ReasoningException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.EXTENSION_ERROR,
    cause: Throwable? = null,
) : RdfExtensionException(message, errorCode, cause)
