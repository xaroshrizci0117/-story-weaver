package com.storyweaver.app.data

/**
 * Reconstructs the linear history from root to [head] along parent pointers.
 * Throws if a cycle is detected.
 */
fun <T> branchPath(
    nodes: List<T>,
    head: String?,
    id: (T) -> String,
    parent: (T) -> String?
): List<T> {
    if (head == null) return emptyList()
    val index = nodes.associateBy(id)
    val seen = mutableSetOf<String>()
    val result = mutableListOf<T>()
    var cursor: String? = head
    while (cursor != null) {
        val key = cursor
        check(seen.add(key)) { "分支存在循环引用" }
        val node = index[key] ?: break
        result.add(node)
        cursor = parent(node)
    }
    return result.asReversed()
}

/**
 * Returns the ordered list of node IDs on the active branch lineage (oldest -> newest).
 */
fun branchLineageIds(turns: List<Turn>, head: String?): List<String> =
    branchPath(turns, head, { it.id }, { it.parent }).map { it.id }

/**
 * Collects friend chat messages strictly belonging to the active branch lineage.
 * Messages from sibling/future/other timelines are excluded.
 */
fun filterMessagesForBranch(
    allMessages: List<FriendMessage>,
    lineageNodeIds: Set<String>,
    includeRootNull: Boolean = false
): List<FriendMessage> = allMessages
    .filter { msg ->
        when {
            msg.nodeId == null -> includeRootNull
            else -> msg.nodeId in lineageNodeIds
        }
    }
    .sortedBy { it.created }
