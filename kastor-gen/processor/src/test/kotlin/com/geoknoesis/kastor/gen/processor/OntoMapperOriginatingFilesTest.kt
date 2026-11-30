// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor

import com.geoknoesis.kastor.gen.processor.internal.core.originatingFiles
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.KSTypeReference
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import kotlin.test.assertEquals

/**
 * A wrapper generated for a hand-written `@Rdf` interface depends on the interface's file, its supertypes' files,
 * and the files declaring referenced property element types and expanded `KSTypeAlias` declarations.
 */
class OntoMapperOriginatingFilesTest {

    private inline fun <reified T> proxy(label: String, crossinline handler: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args?.get(0)
                "toString" -> label
                else -> handler(method.name)
            }
        } as T

    private fun file(name: String): KSFile = proxy(name) { throw UnsupportedOperationException(it) }

    private fun typeRef(type: KSType): KSTypeReference = proxy("ref-$type") { r ->
        when (r) {
            "resolve" -> type
            else -> throw UnsupportedOperationException(r)
        }
    }

    private fun ksType(decl: KSDeclaration, vararg typeArgs: KSType): KSType = proxy("type-$decl") { t ->
        when (t) {
            "getDeclaration" -> decl
            "getArguments" -> typeArgs.map { arg ->
                proxy<KSTypeArgument>("arg-$arg") { a ->
                    when (a) {
                        "getType" -> typeRef(arg)
                        else -> throw UnsupportedOperationException(a)
                    }
                }
            }
            else -> throw UnsupportedOperationException(t)
        }
    }

    private fun property(name: String, type: KSType): KSPropertyDeclaration = proxy("prop-$name") { m ->
        when (m) {
            "getType" -> typeRef(type)
            else -> throw UnsupportedOperationException(m)
        }
    }

    private fun typeAlias(name: String, file: KSFile?, target: KSType): KSTypeAlias = proxy("alias-$name") { m ->
        when (m) {
            "getContainingFile" -> file
            "getType" -> typeRef(target)
            else -> throw UnsupportedOperationException(m)
        }
    }

    private fun declaration(
        name: String,
        file: KSFile?,
        vararg supers: KSClassDeclaration,
        superTypes: List<KSType> = supers.map { ksType(it) },
        properties: List<KSPropertyDeclaration> = emptyList(),
    ): KSClassDeclaration = proxy(name) { m ->
        when (m) {
            "getContainingFile" -> file
            "getSuperTypes" -> superTypes.asSequence().map { typeRef(it) }
            "getDeclarations" -> properties.asSequence()
            else -> throw UnsupportedOperationException(m)
        }
    }

    @Test
    fun `originating files are the declaration file and its supertypes files`() {
        val agentFile = file("Agent.kt")
        val personFile = file("Person.kt")
        val any = declaration("kotlin.Any", null)
        val named = declaration("Named", agentFile, any)
        val agent = declaration("Agent", agentFile, named)
        val person = declaration("Person", personFile, agent, any)

        assertEquals(listOf(personFile, agentFile), originatingFiles(person))
    }

    @Test
    fun `originating files include property element types and expanded typealias chains`() {
        val personFile = file("Person.kt")
        val statusFile = file("Status.kt")
        val tagFile = file("Tag.kt")
        val aliasFile = file("Aliases.kt")
        val superAliasFile = file("SuperAlias.kt")
        val agentFile = file("Agent.kt")

        val listDecl = declaration("kotlin.collections.List", null)
        val status = declaration("Status", statusFile)
        val tag = declaration("Tag", tagFile)
        val statusAlias = typeAlias("StatusAlias", aliasFile, ksType(status))
        val tagListAlias = typeAlias("TagList", aliasFile, ksType(listDecl, ksType(tag)))
        val agent = declaration("Agent", agentFile)
        val agentAlias = typeAlias("AgentAlias", superAliasFile, ksType(agent))

        val person = declaration(
            name = "Person",
            file = personFile,
            superTypes = listOf(ksType(agentAlias)),
            properties = listOf(
                property("status", ksType(statusAlias)),
                property("tags", ksType(tagListAlias)),
            ),
        )

        assertEquals(
            listOf(personFile, superAliasFile, agentFile, aliasFile, statusFile, tagFile),
            originatingFiles(person),
        )
    }
}
