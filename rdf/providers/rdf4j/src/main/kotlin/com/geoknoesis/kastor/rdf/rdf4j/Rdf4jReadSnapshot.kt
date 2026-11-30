// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.rdf4j

import org.eclipse.rdf4j.common.transaction.IsolationLevels
import org.eclipse.rdf4j.repository.RepositoryConnection

/** Pin the connection's read snapshot and return a stamp that identifies the data it sees. */
internal fun beginReadSnapshot(
    connection: RepositoryConnection,
    includeInferred: Boolean,
    committedStamp: () -> Long,
    freshStamp: () -> Long,
): Long {
    val before = committedStamp()
    connection.begin(IsolationLevels.SNAPSHOT)
    // Take the snapshot before associating it with a stamp. hasStatement can stop at the first match.
    connection.hasStatement(null, null, null, includeInferred)
    val after = committedStamp()
    // A commit overlapped snapshot creation. Assign a private stamp so no cache can mistake this snapshot
    // for a known committed state.
    return if (before == after) after else freshStamp()
}
