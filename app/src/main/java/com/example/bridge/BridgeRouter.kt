package com.example.bridge

import java.util.ArrayDeque

/**
 * Pure deterministic shortest-path router over the real observed Bluetooth link-state graph.
 *
 * Rules:
 * - Case A (Direct): If target is a direct neighbor, always returns [source, target].
 * - Case B (Single bridge): Returns [source, bridge, target] if a participating bridge connects both.
 * - Case C (Multi-hop): BFS finds the shortest valid chain with NO artificial 2-3 hop cap.
 * - Intermediate nodes must be participating: mode == ON, or mode == MANUAL with requester authorized.
 * - Avoids cycles and any nodes listed in [excludedNodeIds].
 */
object BridgeRouter {

  fun findShortestRoute(
    sourceNodeId: String,
    targetNodeId: String,
    requesterNodeId: String,
    nodesById: Map<String, BridgeNodeInfo>,
    adjacency: Map<String, Set<String>>,
    excludedNodeIds: Set<String> = emptySet(),
    isAckReturn: Boolean = false,
  ): List<String>? {
    if (sourceNodeId.isBlank() || targetNodeId.isBlank()) return null
    if (sourceNodeId == targetNodeId) return listOf(sourceNodeId)

    // Case A: Direct link always wins
    val directNeighbors = adjacency[sourceNodeId].orEmpty()
    if (targetNodeId in directNeighbors && targetNodeId !in excludedNodeIds) {
      return listOf(sourceNodeId, targetNodeId)
    }

    // Case B & C: Shortest valid path over participating intermediate bridges (no hop cap)
    val visited = HashSet<String>()
    val queue = ArrayDeque<List<String>>()
    visited.add(sourceNodeId)
    visited.addAll(excludedNodeIds)
    queue.add(listOf(sourceNodeId))

    while (queue.isNotEmpty()) {
      val path = queue.removeFirst()
      val current = path.last()
      val neighbors = adjacency[current].orEmpty().sorted()

      for (next in neighbors) {
        if (next == targetNodeId && next !in excludedNodeIds) {
          return path + next
        }
        if (next in visited) continue

        val nextInfo = nodesById[next] ?: continue
        val allowed =
          canRelayForRequester(nextInfo, requesterNodeId) ||
            (isAckReturn && canRelayForRequester(nextInfo, targetNodeId))
        if (!allowed) continue

        visited.add(next)
        queue.add(path + next)
      }
    }

    return null
  }

  fun canRelayForRequester(node: BridgeNodeInfo, requesterNodeId: String): Boolean =
    when (node.mode) {
      BridgeMode.ON -> true
      BridgeMode.MANUAL -> requesterNodeId in node.authorizedRequesterIds
      BridgeMode.OFF -> false
    }

  fun classifyRoute(recipientNodeId: String, path: List<String>?): BridgeRoutePreview {
    if (path == null || path.size < 2) {
      return BridgeRoutePreview(
        recipientNodeId = recipientNodeId,
        routeCase = BridgeRouteCase.NONE,
        path = emptyList(),
        relayCount = 0,
      )
    }
    val relays = (path.size - 2).coerceAtLeast(0)
    val routeCase =
      when (relays) {
        0 -> BridgeRouteCase.DIRECT
        1 -> BridgeRouteCase.SINGLE_BRIDGE
        else -> BridgeRouteCase.MULTI_HOP
      }
    return BridgeRoutePreview(
      recipientNodeId = recipientNodeId,
      routeCase = routeCase,
      path = path,
      relayCount = relays,
    )
  }

  fun buildUndirectedAdjacency(
    localNodeId: String,
    directNeighborIds: Set<String>,
    knownNodes: Map<String, BridgeNodeInfo>,
  ): Map<String, Set<String>> {
    val adj = mutableMapOf<String, MutableSet<String>>()
    fun link(a: String, b: String) {
      if (a.isBlank() || b.isBlank() || a == b) return
      adj.getOrPut(a) { linkedSetOf() }.add(b)
      adj.getOrPut(b) { linkedSetOf() }.add(a)
    }
    directNeighborIds.forEach { link(localNodeId, it) }
    knownNodes.values.forEach { info ->
      info.neighbors.forEach { n -> link(info.nodeId, n) }
    }
    return adj
  }

  fun buildEdges(adjacency: Map<String, Set<String>>): List<BridgeEdge> {
    val seen = HashSet<String>()
    val edges = mutableListOf<BridgeEdge>()
    adjacency.forEach { (from, tos) ->
      tos.forEach { to ->
        val key = if (from < to) "$from|$to" else "$to|$from"
        if (seen.add(key)) {
          edges.add(BridgeEdge(from, to))
        }
      }
    }
    return edges.sortedWith(compareBy({ it.fromNodeId }, { it.toNodeId }))
  }

  fun computeHopDistances(
    localNodeId: String,
    adjacency: Map<String, Set<String>>,
  ): Map<String, Int> {
    val dist = mutableMapOf(localNodeId to 0)
    val queue = ArrayDeque<String>()
    queue.add(localNodeId)
    while (queue.isNotEmpty()) {
      val current = queue.removeFirst()
      val d = dist[current] ?: 0
      adjacency[current].orEmpty().forEach { next ->
        if (next !in dist) {
          dist[next] = d + 1
          queue.add(next)
        }
      }
    }
    return dist
  }

  /**
   * Returns reachable MANUAL bridge nodes that have NOT yet authorized [requesterNodeId],
   * useful for showing a button to request participation authorization.
   */
  fun findUnauthorizedManualBridges(
    localNodeId: String,
    requesterNodeId: String,
    nodesById: Map<String, BridgeNodeInfo>,
    adjacency: Map<String, Set<String>>,
  ): List<BridgeNodeInfo> {
    val distances = computeHopDistances(localNodeId, adjacency)
    return nodesById.values
      .filter {
        it.nodeId != localNodeId &&
          it.mode == BridgeMode.MANUAL &&
          requesterNodeId !in it.authorizedRequesterIds &&
          it.nodeId in distances
      }
      .sortedBy { distances[it.nodeId] ?: Int.MAX_VALUE }
  }
}
