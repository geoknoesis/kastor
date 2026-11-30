// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import com.geoknoesis.kastor.rdf.BindingSet
import com.geoknoesis.kastor.rdf.SparqlQueryResult

public class JenaResultSet(private val rows: List<BindingSet>) : SparqlQueryResult {
    public override fun iterator(): Iterator<BindingSet> = rows.iterator()
    public override fun toList(): List<BindingSet> = rows.toList()
    public override fun first(): BindingSet? = rows.firstOrNull()
    public override fun asSequence(): Sequence<BindingSet> = rows.asSequence()
    public override fun count(): Int = rows.size
}









