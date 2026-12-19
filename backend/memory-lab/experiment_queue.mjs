const PRIORITY = { critical: 0, high: 1, medium: 2, low: 3 };

export function reconcileExperimentQueue(previousQueue, plannedActions, cycleId) {
  const previousItems = new Map(
    (Array.isArray(previousQueue?.items) ? previousQueue.items : []).map(item => [item.id, item])
  );
  const plannedIds = new Set(plannedActions.map(item => item.id));
  const items = [];

  for (const action of plannedActions) {
    const previous = previousItems.get(action.id);
    items.push({
      id: action.id,
      priority: action.priority,
      reason: action.reason,
      requires: action.requires,
      status: previous?.status === "completed" ? "completed" : "pending",
      created_at: previous?.created_at || cycleId,
      updated_at: cycleId,
      resolved_at: null
    });
  }

  for (const previous of previousItems.values()) {
    if (plannedIds.has(previous.id)) continue;
    if (previous.status === "completed" || previous.status === "resolved") {
      items.push(previous);
    } else {
      items.push({
        ...previous,
        status: "resolved",
        updated_at: cycleId,
        resolved_at: cycleId
      });
    }
  }

  items.sort((a, b) =>
    (PRIORITY[a.priority] ?? 99) - (PRIORITY[b.priority] ?? 99) ||
    a.id.localeCompare(b.id)
  );

  return {
    schema_version: 1,
    updated_at: cycleId,
    pending_count: items.filter(item => item.status === "pending").length,
    resolved_count: items.filter(item => item.status === "resolved" || item.status === "completed").length,
    items
  };
}
