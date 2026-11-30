// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.codegen

import com.geoknoesis.kastor.gen.annotations.NestedMode
import com.geoknoesis.kastor.gen.annotations.ValidationAnnotations
import com.geoknoesis.kastor.gen.processor.api.model.JsonLdContext
import com.geoknoesis.kastor.gen.processor.api.model.OntologyModel
import com.geoknoesis.kastor.gen.processor.api.model.ShaclShape
import com.geoknoesis.kastor.gen.processor.internal.codegen.DataClassGenerator
import com.geoknoesis.kastor.gen.processor.internal.codegen.InterfaceGenerator
import com.geoknoesis.kastor.gen.processor.testing.EX
import com.geoknoesis.kastor.gen.processor.testing.KotlinSourceCompiler
import com.geoknoesis.kastor.gen.processor.testing.RecordingLogger
import com.geoknoesis.kastor.gen.processor.testing.prop
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Interfaces and data classes generated with Bean Validation annotations (`JAKARTA`, the `@Rdf` default, and
 * `JAVAX`) must compile. `JAKARTA` compiles against the real `jakarta.validation-api` jar on the test class path
 * (the API that kastor-gen-runtime gives consumers at compile time), so a wrong annotation name, target or member
 * fails. The javax API is not a dependency of the build, so `JAVAX` uses minimal source stubs under the real
 * package name, which still fail when a generator names a class that does not exist.
 */
class ValidationAnnotationsCompilationTest {

    private val emptyContext = JsonLdContext(prefixes = emptyMap(), typeMappings = emptyMap(), propertyMappings = emptyMap())

    private fun model() = OntologyModel(
        listOf(
            ShaclShape(
                EX + "AddressShape", EX + "Address",
                listOf(prop("city", minCount = 1, maxCount = 1)),
            ),
            ShaclShape(
                EX + "PersonShape", EX + "Person",
                listOf(
                    prop("name", minCount = 1).copy(minLength = 2, maxLength = 80, pattern = "^[A-Z].*", patternFlags = "i"),
                    prop("code", maxCount = 1).copy(
                        pattern = "^[A-Z0-9-]+$",
                        additionalPatterns = listOf(com.geoknoesis.kastor.gen.processor.api.model.ShaclPattern("^DOC-", "m")),
                    ),
                    prop("nickname", maxCount = 1),
                    prop("age", datatype = "http://www.w3.org/2001/XMLSchema#int", maxCount = 1)
                        .copy(minInclusive = java.math.BigDecimal("0"), maxExclusive = java.math.BigDecimal("150")),
                    prop("tags", minCount = 1, maxCount = 3),
                    prop("aliases", maxCount = null),
                    prop("home", targetClass = EX + "Address", maxCount = 1),
                    prop("otherAddresses", targetClass = EX + "Address", maxCount = null),
                ),
            ),
        ),
        emptyContext,
    )

    private fun stubs(pkg: String): Map<String, String> = mapOf(
        "${pkg.replace('.', '/')}/Valid.kt" to """
            package $pkg

            annotation class Valid
        """.trimIndent(),
        "${pkg.replace('.', '/')}/constraints/Stubs.kt" to """
            package $pkg.constraints

            annotation class NotNull
            annotation class NotEmpty
            annotation class Size(val min: Int = 0, val max: Int = Int.MAX_VALUE)
            annotation class Pattern(val regexp: String, val flags: Array<Flag> = []) {
                enum class Flag { CASE_INSENSITIVE, MULTILINE, DOTALL }
                annotation class List(vararg val value: Pattern)
            }
            annotation class DecimalMin(val value: String, val inclusive: Boolean = true)
            annotation class DecimalMax(val value: String, val inclusive: Boolean = true)
        """.trimIndent(),
    )

    @Test
    fun `generated interfaces and data classes compile with JAKARTA annotations`() = assertCompiles(ValidationAnnotations.JAKARTA)

    @Test
    fun `generated interfaces and data classes compile with JAVAX annotations`() = assertCompiles(ValidationAnnotations.JAVAX)

    private fun assertCompiles(flavour: ValidationAnnotations) {
        val pkg = if (flavour == ValidationAnnotations.JAKARTA) "jakarta.validation" else "javax.validation"
        val logger = RecordingLogger()
        val interfaces = InterfaceGenerator(logger, flavour).generateInterfaces(model(), "gen.va")
        val standalone = DataClassGenerator(logger, "Record", NestedMode.DATA_CLASS, false, flavour)
            .generateDataClasses(model(), "gen.va")
        val implementing = DataClassGenerator(logger, "ImplRecord", NestedMode.INTERFACE, true, flavour)
            .generateDataClasses(model(), "gen.va")

        val stubs = if (flavour == ValidationAnnotations.JAKARTA) emptyMap() else stubs(pkg)
        val result = KotlinSourceCompiler.compile(interfaces.values + standalone.values + implementing.values, stubs)
        result.assertOk()

        val iface = interfaces.getValue("Person").toString()
        assertTrue("@get:NotNull" in iface && "@get:Size(" in iface && "min = 2" in iface && "max = 80" in iface, iface)
        assertTrue("@get:Pattern(" in iface && "CASE_INSENSITIVE" in iface, iface)
        assertTrue("@get:Pattern.List(" in iface && "MULTILINE" in iface, iface)
        assertTrue(
            "@get:DecimalMin(" in iface && "value = \"0\"" in iface &&
                "@get:DecimalMax(" in iface && "value = \"150\"" in iface && "inclusive = false" in iface,
            iface,
        )
        assertTrue("@get:Valid" in iface && "import $pkg.Valid" in iface, iface)

        val record = standalone.getValue("PersonRecord").toString()
        assertTrue("import $pkg.constraints.NotNull" in record, record)
        assertTrue("@field:NotNull" in record && "@field:NotEmpty" in record && "@field:Size(" in record, record)
        assertTrue("@field:Pattern(" in record && "@field:DecimalMin(" in record && "@field:DecimalMax(" in record, record)
        assertTrue("@field:Valid" in record, record)
        assertFalse("import $pkg.constraints\n" in record, record)

        // Implementing data classes must not duplicate @field: constraints already on @get: of the interface.
        val implRecord = implementing.getValue("PersonImplRecord").toString()
        assertFalse("@field:NotNull" in implRecord || "@field:Valid" in implRecord || "@field:Pattern" in implRecord, implRecord)
    }
}
