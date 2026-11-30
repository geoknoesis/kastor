// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.gen.processor.internal.core

import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias

/**
 * Source files a wrapper for [declaration] is generated from: the declaration's own file, transitively the files of
 * its supertypes, and the files declaring referenced property element types and expanded [KSTypeAlias] declarations
 * (library declarations without a source file are skipped). Order: declaration first, then supertypes depth-first,
 * then referenced member types and aliases, without duplicates.
 */
internal fun originatingFiles(declaration: KSClassDeclaration): List<KSFile> {
  val files = LinkedHashSet<KSFile>()
  val seenClasses = HashSet<KSClassDeclaration>()
  val seenTypes = HashSet<KSType>()

  fun visitType(type: KSType): KSDeclaration {
    var current = type
    val seenAliases = HashSet<KSDeclaration>()
    val firstVisit = seenTypes.add(type)
    while (true) {
      val decl = current.declaration
      if (firstVisit) {
        decl.containingFile?.let(files::add)
        current.arguments.forEach { arg ->
          arg.type?.resolve()?.let { visitType(it) }
        }
      }
      val alias = decl as? KSTypeAlias ?: return decl
      if (!seenAliases.add(alias)) return decl
      current = alias.type.resolve()
    }
  }

  fun visitClass(current: KSClassDeclaration) {
    if (!seenClasses.add(current)) return
    current.containingFile?.let(files::add)
    current.superTypes.forEach { reference ->
      val resolved = reference.resolve()
      (visitType(resolved) as? KSClassDeclaration)?.let(::visitClass)
    }
    current.declarations.forEach { member ->
      if (member is KSPropertyDeclaration) {
        visitType(member.type.resolve())
      }
    }
  }

  visitClass(declaration)
  return files.toList()
}
