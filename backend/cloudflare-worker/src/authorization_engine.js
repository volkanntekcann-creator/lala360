const POLICY_VERSION = "1.0.0";

const MVP_READ_ONLY_OPERATIONS = Object.freeze({
  "memory.search": "search",
  "context.analyze": "analyze",
  "plan.compose": "compose"
});

const deny = reason_code => ({
  decision: "deny",
  reason_code,
  policy_version: POLICY_VERSION
});

const allow = () => ({
  decision: "allow",
  reason_code: "POLICY_MATCH",
  policy_version: POLICY_VERSION
});

const isNonEmptyString = value =>
  typeof value === "string" && value.trim().length > 0;

const isStringArray = value =>
  Array.isArray(value) && value.every(isNonEmptyString);

/**
 * Evaluate a server-constructed authorization context.
 *
 * This function is intentionally pure: it performs no I/O and never executes
 * a tool. Callers must authenticate the principal and resolve registry,
 * resource, consent, delegation and limits before invoking it.
 */
export function evaluateAuthorization(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    return deny("AUTH_UNAUTHENTICATED");
  }

  const { principal, agent, task, tool, resource, consent, delegation, limits } = input;

  // 1. The principal must already have been authenticated by the server.
  if (!principal || principal.authenticated !== true ||
      !isNonEmptyString(principal.userId)) {
    return deny("AUTH_UNAUTHENTICATED");
  }

  // 2. Agent identity and version must resolve from the server registry.
  if (!agent || !isNonEmptyString(agent.id)) {
    return deny("AGENT_UNKNOWN");
  }
  if (agent.enabled !== true || agent.versionAllowed !== true ||
      !isStringArray(agent.allowedTaskTypes) ||
      !isStringArray(agent.allowedToolIds) ||
      !isStringArray(agent.allowedDataScopes)) {
    return deny("AGENT_DISABLED");
  }

  // 3. Task type is normalized by the server and must be agent-allowed.
  if (!task || !isNonEmptyString(task.type) ||
      !agent.allowedTaskTypes.includes(task.type)) {
    return deny("TASK_NOT_ALLOWED");
  }

  // 4. Tool identity and operation must match the server registry.
  if (!tool || !isNonEmptyString(tool.id)) {
    return deny("TOOL_UNKNOWN");
  }
  if (tool.enabled !== true ||
      !isStringArray(tool.allowedOperations) ||
      !isStringArray(tool.dataScopes)) {
    return deny("TOOL_DISABLED");
  }
  if (!isNonEmptyString(tool.version) || tool.versionAllowed !== true) {
    return deny("TOOL_VERSION_INVALID");
  }
  if (!agent.allowedToolIds.includes(tool.id) ||
      !isNonEmptyString(tool.operation) ||
      !tool.allowedOperations.includes(tool.operation)) {
    return deny("OPERATION_NOT_ALLOWED");
  }

  // 5. Resolve the target and tenant ownership before policy evaluation.
  // The resource scope must be permitted by BOTH the agent and this tool.
  if (!resource || resource.resolved !== true ||
      !isNonEmptyString(resource.target) ||
      !isNonEmptyString(resource.ownerUserId) ||
      !isNonEmptyString(resource.dataScope) ||
      !agent.allowedDataScopes.includes(resource.dataScope)) {
    return deny("RESOURCE_SCOPE_INVALID");
  }
  if (!tool.dataScopes.includes(resource.dataScope)) {
    return deny("TOOL_SCOPE_INVALID");
  }
  if (resource.ownerUserId !== principal.userId) {
    return deny("TENANT_MISMATCH");
  }

  // 6. Memory consent must be verified by the authoritative server source.
  if (tool.id === "memory.search" &&
      (!consent || consent.verified !== true ||
       consent.memoryReadAllowed !== true ||
       !isNonEmptyString(consent.version))) {
    return deny("MEMORY_CONSENT_MISSING");
  }

  // 7. Delegated work can never exceed its parent's data-scope set.
  if (!delegation || typeof delegation.delegated !== "boolean") {
    return deny("DELEGATION_EXCEEDS_PARENT");
  }
  if (delegation.delegated === true) {
    if (!isStringArray(delegation.parentDataScopes) ||
        !isStringArray(delegation.requestedDataScopes) ||
        delegation.requestedDataScopes.some(
          scope => !delegation.parentDataScopes.includes(scope)
        ) ||
        !delegation.requestedDataScopes.includes(resource.dataScope)) {
      return deny("DELEGATION_EXCEEDS_PARENT");
    }
  }

  // 8. Limits must be affirmatively checked by the server.
  if (!limits || limits.withinLimits !== true) {
    return deny("LIMIT_EXCEEDED");
  }

  // 9. First MVP: explicitly allowlisted read-only tools only.
  const expectedOperation = MVP_READ_ONLY_OPERATIONS[tool.id];
  if (!expectedOperation || tool.operation !== expectedOperation ||
      tool.readOnly !== true || tool.sideEffect !== false) {
    return deny("TOOL_NOT_IN_MVP_ALLOWLIST");
  }

  return allow();
}

export { POLICY_VERSION };
