export type DecisionAction = 'ALLOW' | 'DENY' | 'REQUIRE_APPROVAL';
export type Agent = { id: string; agentKey: string; name: string; description?: string; version: string; status: string; contentHash?: string; riskLevel?: string; owner?: string; manifest?: Record<string, unknown> };
export type Tool = { id: string; toolKey: string; name: string; version: string; riskLevel?: string; inputSchema?: Record<string, unknown>; outputSchema?: Record<string, unknown> };
export type Session = { id: string; sessionKey: string; agentId: string; subject?: string; status: string; startedAt: string };
export type TraceAccepted = { traceId: string; acceptedSpanCount: number; status: string; requestId?: string; spanId: string };
export type Approval = { id: string; status: string; toolCallId: string; requestedBy: string; requestedAt: string; expiresAt: string; decidedBy?: string; decisionReason?: string; decidedAt?: string; decisionId?: string; target?: unknown; riskReason?: string; policyVersion?: string; action?: string; requiredApprovals?: number; currentApprovalCount?: number; currentApproverCount?: number; approvalCount?: number; approvers?: unknown[]; executionStatus?: string; requestBinding?: string; requestId?: string };
export type JsonValue = string | number | boolean | null | JsonValue[] | { [key: string]: JsonValue };
export type TimelineEvent = { sequenceNo: number; eventType: string; occurredAt: string; eventHash: string; previousHash?: string; summary?: Record<string, JsonValue> };
export type Verification = { traceId: string; valid: boolean; checkedEvents: number; firstHash: string | null; lastHash: string | null; brokenAtSequence?: number | null; verifiedAt: string; requestId?: string };
export type Problem = { detail?: string; title?: string; requestId?: string; code?: string };
export class ApiError extends Error { requestId?: string; status?: number; constructor(message: string, status?: number, requestId?: string) { super(message); this.name = 'ApiError'; this.status = status; this.requestId = requestId; } }

// Development uses the Vite proxy through a relative URL. Production can set VITE_API_BASE_URL.
const base = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/, '');
export const apiBase = base || '(same-origin via Vite proxy)';
export const isLocalDemo = import.meta.env.VITE_LOCAL_DEMO === 'true';
const identity = import.meta.env.VITE_DEMO_IDENTITY || 'demo-operator';
const reviewerIdentity = import.meta.env.VITE_REVIEWER_IDENTITY || 'demo-reviewer';
const apiToken = import.meta.env.VITE_API_TOKEN || '';

function addRequestId<T>(body: T, requestId: string | null): T { if (body && typeof body === 'object' && requestId) Object.assign(body as object, { requestId }); return body; }
async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers); headers.set('Accept', 'application/json'); if (apiToken) headers.set('Authorization', `Bearer ${apiToken}`); if (isLocalDemo && !headers.has('X-Demo-Identity')) headers.set('X-Demo-Identity', identity); if (init?.body) headers.set('Content-Type', 'application/json');
  let response: Response;
  try { response = await fetch(base + path, { ...init, headers }); } catch { throw new ApiError("Cannot connect to backend API"); }
  const requestId = response.headers.get('X-Request-Id'); const body = await response.json().catch(() => null) as T | Problem | null;
  if (!response.ok) { const problem = body as Problem | null; throw new ApiError(problem?.detail || problem?.title || "API request failed (" + response.status + ")", response.status, problem?.requestId || requestId || undefined); }
  return addRequestId(body as T, requestId);
}
const idem = () => crypto.randomUUID();
export const client = {
  listAgents: () => request<{ items: Agent[] }>('/api/v1/agents?page=0&size=50'),
  getAgent: (id: string) => request<Agent>(`/api/v1/agents/${id}`),
  listTools: () => request<{ items: Tool[] }>('/api/v1/tools?page=0&size=100'),
  createSession: (agentId: string) => request<Session>('/api/v1/sessions', { method: 'POST', headers: { 'Idempotency-Key': idem() }, body: JSON.stringify({ sessionKey: `console-${crypto.randomUUID()}`, agentId, ...(isLocalDemo ? { subject: identity } : {}) }) }),
  ingestTrace: (sessionId: string, agentId: string) => { const traceId = crypto.randomUUID(); const spanId = crypto.randomUUID(); const now = new Date().toISOString(); return request<TraceAccepted>(`/api/v1/sessions/${sessionId}/traces`, { method: 'POST', headers: { 'Idempotency-Key': idem() }, body: JSON.stringify({ traceId, rootSpanId: spanId, metadata: { agentId, source: 'trusttrace-console' }, spans: [{ spanId, kind: 'AGENT', name: 'policy simulation', sequenceNo: 1, startAt: now, status: 'RUNNING', attributes: { source: 'console' } }] }) }).then(result => ({ ...result, traceId, spanId })); },
  evaluate: (body: { traceId: string; spanId: string; agentId: string; toolId: string; input: Record<string, unknown>; context?: Record<string, unknown> }) => request<{ decisionId: string; action: DecisionAction; riskScore: number; policyVersion: string; reasons: string[]; approvalId?: string; decidedAt: string; requestId?: string }>('/api/v1/governance/decisions', { method: 'POST', headers: { 'Idempotency-Key': idem() }, body: JSON.stringify({ ...body, ...(isLocalDemo ? { requestedBy: identity } : {}) }) }),
  listApprovals: (status?: string) => request<{ items: Approval[] }>(`/api/v1/approvals?page=0&size=50${status ? `&status=${encodeURIComponent(status)}` : ''}`),
  getApproval: (id: string) => request<Approval>(`/api/v1/approvals/${id}`),
  decideApproval: (id: string, decision: 'APPROVED' | 'REJECTED', reason: string) => request<Approval>(`/api/v1/approvals/${id}/decision`, { method: 'POST', headers: { 'Idempotency-Key': idem(), ...(isLocalDemo ? { 'X-Demo-Identity': reviewerIdentity } : {}) }, body: JSON.stringify({ decision, reason }) }),
  timeline: (traceId: string) => request<{ items: TimelineEvent[]; totalElements: number }>(`/api/v1/traces/${encodeURIComponent(traceId)}/timeline?page=0&size=100`),
  verify: (traceId: string) => request<Verification>(`/api/v1/traces/${encodeURIComponent(traceId)}/evidence/verify`, { method: 'POST', body: JSON.stringify({}) })
};

export const fallbackAgents: Agent[] = [{ id: 'demo-agent', agentKey: 'demo.support-agent', name: 'Demo Support Agent', description: 'Fallback data shown only when backend is unavailable', version: '1.0.0', status: 'ACTIVE', riskLevel: 'MEDIUM' }];
export const fallbackTools: Tool[] = [{ id: 'demo-tool', toolKey: 'demo.ticket.lookup', name: 'Demo Ticket lookup', version: '1.0.0', riskLevel: 'LOW' }];
export const fallbackApprovals: Approval[] = [{ id: 'demo-approval', status: 'PENDING', toolCallId: 'demo-tool-call', requestedBy: 'Demo requester', requestedAt: '2026-12-26T08:42:00Z', expiresAt: '2026-12-27T08:42:00Z', target: { service: 'demo-service', environment: 'production' }, riskReason: 'Demo fallback approval', policyVersion: 'demo-policy' }];


