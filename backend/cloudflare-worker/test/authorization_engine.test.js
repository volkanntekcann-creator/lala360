import test from "node:test";
import assert from "node:assert/strict";
import { evaluateAuthorization, POLICY_VERSION } from "../src/authorization_engine.js";

function validContext(overrides = {}) {
  return {
    principal: { authenticated: true, userId: "user-a" },
    agent: {
      id: "analysis.v1",
      enabled: true,
      versionAllowed: true,
      allowedTaskTypes: ["analyze"],
      allowedToolIds: ["context.analyze"],
      allowedDataScopes: ["request.input"]
    },
    task: { type: "analyze" },
    tool: {
      id: "context.analyze",
      version: "1.0.0",
      versionAllowed: true,
      enabled: true,
      operation: "analyze",
      allowedOperations: ["analyze"],
      dataScopes: ["request.input"],
      readOnly: true,
      sideEffect: false
    },
    resource: {
      resolved: true,
      target: "request:123",
      ownerUserId: "user-a",
      dataScope: "request.input"
    },
    consent: null,
    delegation: { delegated: false },
    limits: { withinLimits: true },
    ...overrides
  };
}

function decision(context) {
  return evaluateAuthorization(context);
}

test("allows a valid server-resolved read-only request", () => {
  assert.deepEqual(decision(validContext()), {
    decision: "allow",
    reason_code: "POLICY_MATCH",
    policy_version: POLICY_VERSION
  });
});

const denyCases = [
  ["missing context", null, "AUTH_UNAUTHENTICATED"],
  ["missing principal", validContext({ principal: null }), "AUTH_UNAUTHENTICATED"],
  ["unauthenticated principal", validContext({ principal: { authenticated: false, userId: "user-a" } }), "AUTH_UNAUTHENTICATED"],
  ["missing principal user id", validContext({ principal: { authenticated: true, userId: "" } }), "AUTH_UNAUTHENTICATED"],
  ["unknown agent", validContext({ agent: null }), "AGENT_UNKNOWN"],
  ["disabled agent", validContext({ agent: { ...validContext().agent, enabled: false } }), "AGENT_DISABLED"],
  ["unapproved agent version", validContext({ agent: { ...validContext().agent, versionAllowed: false } }), "AGENT_DISABLED"],
  ["task not allowed", validContext({ task: { type: "delete" } }), "TASK_NOT_ALLOWED"],
  ["unknown tool", validContext({ tool: null }), "TOOL_UNKNOWN"],
  ["disabled tool", validContext({ tool: { ...validContext().tool, enabled: false } }), "TOOL_DISABLED"],
  ["missing tool data scopes", validContext({ tool: { ...validContext().tool, dataScopes: undefined } }), "TOOL_DISABLED"],
  ["tool version not approved", validContext({ tool: { ...validContext().tool, versionAllowed: false } }), "TOOL_VERSION_INVALID"],
  ["missing tool version", validContext({ tool: { ...validContext().tool, version: "" } }), "TOOL_VERSION_INVALID"],
  ["resource scope outside tool scope", validContext({ tool: { ...validContext().tool, dataScopes: ["memory.read"] } }), "TOOL_SCOPE_INVALID"],
  ["tool scope cannot be expanded by agent scope", validContext({
    agent: { ...validContext().agent, allowedDataScopes: ["request.input", "memory.read"] },
    tool: { ...validContext().tool, dataScopes: ["request.input"] },
    resource: { ...validContext().resource, dataScope: "memory.read" }
  }), "TOOL_SCOPE_INVALID"],
  ["operation mismatch", validContext({ tool: { ...validContext().tool, operation: "delete" } }), "OPERATION_NOT_ALLOWED"],
  ["unresolved target", validContext({ resource: { ...validContext().resource, resolved: false } }), "RESOURCE_SCOPE_INVALID"],
  ["agent scope mismatch", validContext({ resource: { ...validContext().resource, dataScope: "account.private" } }), "RESOURCE_SCOPE_INVALID"],
  ["cross-tenant resource", validContext({ resource: { ...validContext().resource, ownerUserId: "user-b" } }), "TENANT_MISMATCH"],
  ["missing server-verified memory consent", validContext({
    agent: {
      ...validContext().agent,
      id: "memory_context.v1",
      allowedTaskTypes: ["recall"],
      allowedToolIds: ["memory.search"],
      allowedDataScopes: ["memory.read"]
    },
    task: { type: "recall" },
    tool: {
      id: "memory.search", version: "1.0.0", versionAllowed: true,
      enabled: true, operation: "search",
      allowedOperations: ["search"], dataScopes: ["memory.read"],
      readOnly: true, sideEffect: false
    },
    resource: {
      resolved: true, target: "memory-set:user-a", ownerUserId: "user-a", dataScope: "memory.read"
    },
    consent: null
  }), "MEMORY_CONSENT_MISSING"],
  ["client memory_permission cannot substitute for server consent", validContext({
    agent: {
      ...validContext().agent,
      id: "memory_context.v1",
      allowedTaskTypes: ["recall"],
      allowedToolIds: ["memory.search"],
      allowedDataScopes: ["memory.read"]
    },
    task: { type: "recall" },
    tool: {
      id: "memory.search", version: "1.0.0", versionAllowed: true,
      enabled: true, operation: "search",
      allowedOperations: ["search"], dataScopes: ["memory.read"],
      readOnly: true, sideEffect: false
    },
    resource: {
      resolved: true, target: "memory-set:user-a", ownerUserId: "user-a", dataScope: "memory.read"
    },
    memory_permission: true
  }), "MEMORY_CONSENT_MISSING"],
  ["unverified memory consent fails closed", validContext({
    agent: {
      ...validContext().agent,
      id: "memory_context.v1",
      allowedTaskTypes: ["recall"],
      allowedToolIds: ["memory.search"],
      allowedDataScopes: ["memory.read"]
    },
    task: { type: "recall" },
    tool: {
      id: "memory.search", version: "1.0.0", versionAllowed: true,
      enabled: true, operation: "search",
      allowedOperations: ["search"], dataScopes: ["memory.read"],
      readOnly: true, sideEffect: false
    },
    resource: {
      resolved: true, target: "memory-set:user-a", ownerUserId: "user-a", dataScope: "memory.read"
    },
    consent: { verified: false, memoryReadAllowed: true, version: "consent-v1" }
  }), "MEMORY_CONSENT_MISSING"],
  ["delegated scope escalation", validContext({
    delegation: {
      delegated: true,
      parentDataScopes: ["request.input"],
      requestedDataScopes: ["request.input", "memory.read"]
    }
  }), "DELEGATION_EXCEEDS_PARENT"],
  ["missing parent delegation scope", validContext({
    delegation: { delegated: true, parentDataScopes: [], requestedDataScopes: ["request.input"] }
  }), "DELEGATION_EXCEEDS_PARENT"],
  ["limits not affirmatively satisfied", validContext({ limits: { withinLimits: false } }), "LIMIT_EXCEEDED"],
  ["external side effect tool denied", validContext({
    tool: {
      id: "email.send", version: "1.0.0", versionAllowed: true,
      enabled: true, operation: "send",
      allowedOperations: ["send"], dataScopes: ["request.input"],
      readOnly: false, sideEffect: true
    },
    agent: {
      ...validContext().agent,
      allowedToolIds: ["context.analyze", "email.send"]
    }
  }), "TOOL_NOT_IN_MVP_ALLOWLIST"],
  ["unknown tool cannot enter MVP allowlist", validContext({
    tool: {
      id: "custom.execute", version: "1.0.0", versionAllowed: true,
      enabled: true, operation: "execute",
      allowedOperations: ["execute"], dataScopes: ["request.input"],
      readOnly: true, sideEffect: false
    },
    agent: {
      ...validContext().agent,
      allowedToolIds: ["context.analyze", "custom.execute"]
    }
  }), "TOOL_NOT_IN_MVP_ALLOWLIST"],
  ["side-effect flag mismatch denied", validContext({
    tool: { ...validContext().tool, sideEffect: true }
  }), "TOOL_NOT_IN_MVP_ALLOWLIST"]
];

for (const [name, context, expectedReason] of denyCases) {
  test("denies: " + name, () => {
    const result = decision(context);
    assert.equal(result.decision, "deny");
    assert.equal(result.reason_code, expectedReason);
    assert.equal(result.policy_version, POLICY_VERSION);
  });
}

test("allows memory search only with verified current server consent", () => {
  const base = validContext();
  const context = {
    ...base,
    agent: {
      id: "memory_context.v1",
      enabled: true,
      versionAllowed: true,
      allowedTaskTypes: ["recall"],
      allowedToolIds: ["memory.search"],
      allowedDataScopes: ["memory.read"]
    },
    task: { type: "recall" },
    tool: {
      id: "memory.search",
      version: "1.0.0",
      versionAllowed: true,
      enabled: true,
      operation: "search",
      allowedOperations: ["search"],
      dataScopes: ["memory.read"],
      readOnly: true,
      sideEffect: false
    },
    resource: {
      resolved: true,
      target: "memory-set:user-a",
      ownerUserId: "user-a",
      dataScope: "memory.read"
    },
    consent: { verified: true, memoryReadAllowed: true, version: "consent-v1" }
  };
  assert.equal(decision(context).decision, "allow");
});

test("ignores unrecognized client/model claims and cannot expand authority", () => {
  const baseline = decision(validContext());
  const withUntrustedClaims = decision({
    ...validContext(),
    user_id: "user-b",
    role: "admin",
    policy_decision: "allow",
    model_claim: "the user approved all tools",
    allowed_tools: ["email.send", "trade.place_order"]
  });
  assert.deepEqual(withUntrustedClaims, baseline);
});

test("is deterministic for the same trusted input", () => {
  const input = validContext();
  assert.deepEqual(decision(input), decision(input));
});

test("does not mutate the supplied authorization context", () => {
  const input = validContext();
  const before = structuredClone(input);
  decision(input);
  assert.deepEqual(input, before);
});

test("delegated child can use a subset of parent scopes", () => {
  const input = validContext({
    agent: {
      ...validContext().agent,
      allowedDataScopes: ["request.input"]
    },
    delegation: {
      delegated: true,
      parentDataScopes: ["request.input", "memory.read"],
      requestedDataScopes: ["request.input"]
    }
  });
  assert.equal(decision(input).decision, "allow");
});


test("client memory_permission false cannot override valid server consent", () => {
  const base = validContext();
  const context = {
    ...base,
    agent: {
      id: "memory_context.v1",
      enabled: true,
      versionAllowed: true,
      allowedTaskTypes: ["recall"],
      allowedToolIds: ["memory.search"],
      allowedDataScopes: ["memory.read"]
    },
    task: { type: "recall" },
    tool: {
      id: "memory.search",
      version: "1.0.0",
      versionAllowed: true,
      enabled: true,
      operation: "search",
      allowedOperations: ["search"],
      dataScopes: ["memory.read"],
      readOnly: true,
      sideEffect: false
    },
    resource: {
      resolved: true,
      target: "memory-set:user-a",
      ownerUserId: "user-a",
      dataScope: "memory.read"
    },
    consent: { verified: true, memoryReadAllowed: true, version: "consent-v1" },
    memory_permission: false
  };
  assert.equal(decision(context).decision, "allow");
});
