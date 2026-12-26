import { useCallback, useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { Activity, AlertTriangle, ArrowRight, Bot, Check, ChevronRight, Clock3, FileCheck2, Fingerprint, Gauge, GitBranch, LayoutDashboard, ListChecks, Menu, RefreshCw, Search, ShieldAlert, ShieldCheck, SlidersHorizontal, X, XCircle } from './icons';
import { Agent, ApiError, Approval, DecisionAction, TimelineEvent, Verification, client, fallbackAgents, fallbackApprovals, fallbackTools, isLocalDemo } from './api';

type Page = 'overview' | 'agents' | 'agent' | 'policy' | 'approvals' | 'approval' | 'trace' | 'events' | 'evidence';
type Remote<T> = { status: 'loading' | 'success' | 'error'; data: T | null; error?: ApiError; fallback: boolean };
type Locale = 'zh' | 'en';
const translations: Record<string, string> = {
  'Overview':'总览',
  'Policy decisions':'策略决策',
  'Approvals':'审批',
  'Trace timeline':'Trace 时间线',
  'Risk events':'风险事件',
  'Audit evidence':'审计证据',
  'Agent Governance':'Agent 治理',
  'Demo tenant':'演示租户',
  'API facts are live':'API 实时数据',
  'Real API':'真实 API',
  'Detail':'详情',
  'Main navigation':'主导航',
  'Close navigation':'关闭导航',
  'Open navigation':'打开导航',
  'Governance overview':'治理总览',
  'Server backed asset and approval summary.':'基于服务器数据的资产与审批摘要。',
  'Refresh':'刷新',
  'Registered agents':'已注册 Agent',
  'From API':'来自 API',
  'Active agents':'活跃 Agent',
  'status = ACTIVE':'状态 = ACTIVE',
  'Pending approvals':'待审批',
  'Endpoint unavailable in current contract':'当前 API 契约未提供此接口',
  'Agent assets':'Agent 资产',
  'SERVER DATA':'服务器数据',
  'Approval inbox':'审批收件箱',
  'Open queue':'打开队列',
  'No agents returned by server':'服务器未返回 Agent',
  'No approvals returned by server':'服务器未返回审批',
  'Agent directory':'Agent 目录',
  'Server registered Agent assets.':'服务器注册的 Agent 资产。',
  'Search agents':'搜索 Agent',
  'Search name or key':'搜索名称或标识',
  'SERVER AGENTS':'服务器 Agent',
  'Agent':'Agent',
  'Version':'版本',
  'Status':'状态',
  'Risk':'风险',
  'Real ID':'真实 ID',
  'No matching agents returned by server':'没有匹配的 Agent',
  'Back to agents':'返回 Agent 列表',
  'Agent detail':'Agent 详情',
  'Server Agent detail':'服务器 Agent 详情',
  'Agent profile':'Agent 配置',
  'SERVER AGENT':'服务器 Agent',
  'Created':'创建时间',
  'Content hash':'内容哈希',
  'Tool inventory':'工具清单',
  'SERVER TOOLS':'服务器工具',
  'No tools returned by server':'服务器未返回工具',
  'Policy decision workbench':'策略决策工作台',
  'Load real Agent and Tool resources before creating a Session and Trace.':'创建 Session 和 Trace 前先加载真实 Agent 与 Tool 资源。',
  'Loading Agent and Tool resources...':'正在加载 Agent 和 Tool 资源…',
  'Create real Session and Trace resources, then submit a policy request.':'创建真实 Session 和 Trace 资源，然后提交策略请求。',
  'Scenario':'场景',
  'SERVER CONTEXT':'服务器上下文',
  'Controlled retrieval':'受控检索',
  'Production change':'生产环境变更',
  'Expense posting':'费用入账',
  'Uses the currently loaded Agent and Tool':'使用当前加载的 Agent 和 Tool',
  'REAL REQUEST CONTEXT':'真实请求上下文',
  'Session and Trace created before submit':'提交前创建 Session 和 Trace',
  'Creating context...':'正在创建上下文…',
  'Submit decision':'提交策略决策',
  'Decision result':'决策结果',
  'SERVER RESPONSE':'服务器响应',
  'Waiting for server response':'等待服务器响应',
  'The request uses real Agent, Tool, Session and Trace IDs':'请求使用真实 Agent、Tool、Session 和 Trace ID',
  'Risk score':'风险评分',
  'Reasons from server':'服务器返回的原因',
  'Decision ID':'决策 ID',
  'Policy version':'策略版本',
  'Request ID':'请求 ID',
  'Approval ID':'审批 ID',
  'Session ID':'Session ID',
  'Trace ID':'Trace ID',
  'Header did not include one':'响应头未提供',
  'Server created an approval request':'服务器已创建审批请求',
  'Open':'打开',
  'Approval queue':'审批队列',
  'Read server approval requests.':'读取服务器审批请求。',
  'Server status is the source of truth.':'审批状态以服务器数据为准。',
  'Pending':'待处理',
  'Approved':'已批准',
  'Rejected':'已拒绝',
  'All':'全部',
  'approval requests':'条审批请求',
  'SERVER APPROVALS':'服务器审批',
  'Requester':'申请人',
  'Target':'目标',
  'Expires':'过期时间',
  'No risk reason returned by server':'服务器未返回风险原因',
  'Policy':'策略',
  'No approval requests returned by server':'服务器未返回审批请求',
  'Back to queue':'返回审批队列',
  'Approval detail':'审批详情',
  'All fields below come from the server approval object.':'以下字段均来自服务器审批对象。',
  'Request context':'请求上下文',
  'SERVER APPROVAL':'服务器审批',
  'Action':'操作',
  'Required approvals':'所需审批数',
  'Current approver count':'当前审批人数',
  'Execution status':'执行状态',
  'Tool call ID':'Tool call ID',
  'Requested':'申请时间',
  'Decided by':'审批人',
  'RISK REASON':'风险原因',
  'Target and parameters':'目标与参数',
  'SERVER TARGET':'服务器目标',
  'Values shown here are server response fields':'此处显示的值来自服务器响应',
  'Make a decision':'审批操作',
  'A non-empty reason is required':'必须填写原因',
  'Decision reason':'审批原因',
  'Reject':'拒绝',
  'Approve':'批准',
  'Recorded':'已记录',
  'Server event':'服务器事件',
  'No events returned by server':'服务器未返回事件',
  'Load server events and keep verification states separate from event loading.':'加载服务器事件并独立显示校验状态。',
  'Verify hash chain':'校验哈希链',
  'Evidence verification':'证据校验',
  'Enter a server Trace ID to load and verify.':'输入服务器 Trace ID 以加载并校验。',
  'Server Trace ID':'服务器 Trace ID',
  'Load and verify':'加载并校验',
  'Paste server Trace ID':'粘贴服务器 Trace ID',
  'Load trace':'加载 Trace',
  'Verification in progress':'正在校验证据',
  'Waiting for server result':'等待服务器返回结果',
  'Enter a server Trace ID and load it':'输入服务器 Trace ID 并加载',
  'Loading trace events...':'正在加载 Trace 事件…',
  'Server returned no events for this Trace':'服务器未返回此 Trace 的事件',
  'events':'个事件',
  'SERVER TIMELINE':'服务器时间线',
  'Evidence manifest':'证据清单',
  'Event count':'事件数',
  'First hash':'首个哈希',
  'Last hash':'末尾哈希',
  'Broken sequence':'断裂序号',
  'Hash chain valid':'哈希链有效',
  'Hash chain invalid':'哈希链无效',
  'Verification request error':'证据校验请求出错',
  'The verification request failed':'证据校验请求失败',
  'No evidence events':'没有证据事件',
  'The current API contract does not expose a risk event query endpoint.':'当前 API 契约未提供风险事件查询接口。',
  'No server risk event data is available':'暂无服务器风险事件数据',
  'Loading from API...':'正在从 API 加载…',
  'Request failed':'请求失败',
  'The service is unavailable':'服务暂不可用',
  'Demo fallback. The API was unavailable, so these values are not server state.':'演示回退数据。API 暂不可用，这些内容并非服务器状态。',
  'Demo fallback: backend unavailable, no real decision was submitted':'演示回退：后端不可用，未提交真实决策',
  'No Agent or Tool is available from the server':'服务器没有可用的 Agent 或 Tool',
  'Decision request failed':'决策请求失败',
  'Approval request failed':'审批请求失败',
  'Trace request failed':'Trace 请求失败',
  'Verification request failed':'证据校验请求失败',
  'Loading':'加载中',
  'ACTIVE':'活跃',
  'PENDING':'待处理',
  'APPROVED':'已批准',
  'REJECTED':'已拒绝',
  'EXPIRED':'已过期',
  'CRITICAL':'严重',
  'HIGH':'高',
  'MEDIUM':'中',
  'LOW':'低',
  'ALLOW':'允许',
  'DENY':'拒绝',
  'REQUIRE_APPROVAL':'需要审批'
};
const reverseTranslations = Object.fromEntries(Object.entries(translations).map(([english, chinese]) => [chinese, english]));
function localizeNode(node: Text, locale: Locale) {
  const text = node.nodeValue || '';
  const leading = text.match(/^\s*/)?.[0] || '';
  const trailing = text.match(/\s*$/)?.[0] || '';
  const value = text.trim();
  const translated = locale === 'zh' ? translations[value] || value : reverseTranslations[value] || value;
  const localizedText = `${leading}${translated}${trailing}`;
  if (localizedText !== text) node.nodeValue = localizedText;
}
function localizeAttributes(root: ParentNode, locale: Locale) {
  root.querySelectorAll<HTMLElement>('[placeholder], [aria-label], [title]').forEach(element => {
    (['placeholder', 'aria-label', 'title'] as const).forEach(attribute => {
      const value = element.getAttribute(attribute);
      if (value) element.setAttribute(attribute, (locale === 'zh' ? translations[value] : reverseTranslations[value]) || value);
    });
  });
}
const nav = [{ id: 'overview', label: 'Overview', icon: LayoutDashboard }, { id: 'agents', label: 'Agents', icon: Bot }, { id: 'policy', label: 'Policy decisions', icon: SlidersHorizontal }, { id: 'approvals', label: 'Approvals', icon: ListChecks }, { id: 'trace', label: 'Trace timeline', icon: GitBranch }, { id: 'events', label: 'Risk events', icon: ShieldAlert }, { id: 'evidence', label: 'Audit evidence', icon: FileCheck2 }];
const fmt = (value?: string | null) => value && !Number.isNaN(Date.parse(value)) ? new Intl.DateTimeFormat('en-US', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }).format(new Date(value)) : '-';
const display = (value: unknown) => typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean' ? String(value) : value == null ? '-' : JSON.stringify(value);
const pageFromHash = (): Page => { const value = window.location.hash.slice(1).split('/')[0] as Page; return nav.some(item => item.id === value) || value === 'agent' || value === 'approval' ? value : 'overview'; };
const navigate = (page: Page, id?: string) => { window.location.hash = `#${page}${id ? `/${encodeURIComponent(id)}` : ''}`; };

function useRemote<T>(loader: () => Promise<T>, fallback: T | null, deps: unknown[] = []): Remote<T> & { reload: () => void } {
  const [state, setState] = useState<Remote<T>>({ status: 'loading', data: null, fallback: false });
  const load = useCallback(() => { setState({ status: 'loading', data: null, fallback: false }); loader().then(data => setState({ status: 'success', data, fallback: false })).catch(error => setState({ status: 'error', data: isLocalDemo ? fallback : null, fallback: isLocalDemo && fallback !== null, error: error instanceof ApiError ? error : new ApiError('Request failed') })); }, deps);
  useEffect(() => { load(); }, [load]);
  return { ...state, reload: load };
}
function Status({ children, tone = 'neutral' }: { children: ReactNode; tone?: string }) { return <span className={`status ${tone}`}>{children}</span>; }
function Panel({ title, eyebrow, action, children }: { title: string; eyebrow?: string; action?: ReactNode; children: ReactNode }) { return <section className="panel"><div className="panel-head"><div>{eyebrow && <div className="eyebrow">{eyebrow}</div>}<h2>{title}</h2></div>{action}</div>{children}</section>; }
function Header({ title, subtitle, action }: { title: string; subtitle: string; action?: ReactNode }) { return <div className="page-header"><div><div className="eyebrow">TRUSTTRACE / CONTROL PLANE</div><h1>{title}</h1><p>{subtitle}</p></div>{action}</div>; }
function Loading({ label = 'Loading from API...' }: { label?: string }) { return <div className="state-card loading-state"><RefreshCw className="spin" size={20} /><span>{label}</span></div>; }
function Empty({ label }: { label: string }) { return <div className="state-card"><Activity size={21} /><span>{label}</span></div>; }
function ErrorView({ error }: { error?: ApiError }) { return <div className="state-card error-state"><AlertTriangle size={20} /><div><strong>Request failed</strong><span>{error?.message || 'The service is unavailable'}</span>{error?.requestId && <code>request_id: {error.requestId}</code>}</div></div>; }
function Fallback({ show }: { show: boolean }) { return show ? <div className="demo-notice"><span className="pulse" />Demo fallback. The API was unavailable, so these values are not server state.</div> : null; }
function Risk({ value = 'MEDIUM' }: { value?: string }) { const tone = value === 'CRITICAL' || value === 'HIGH' ? 'danger' : value === 'MEDIUM' ? 'warning' : 'success'; return <Status tone={tone}>{value}</Status>; }
function Action({ value }: { value: DecisionAction | string }) { const tone = value === 'ALLOW' ? 'success' : value === 'DENY' ? 'danger' : 'warning'; return <span className={`decision ${tone}`}>{value}</span>; }
function Layout({ page, children, locale, onLocaleChange }: { page: Page; children: ReactNode; locale: Locale; onLocaleChange: () => void }) { const [open, setOpen] = useState(false); return <div className="app-shell"><aside className={open ? 'sidebar open' : 'sidebar'}><div className="brand"><div className="brand-mark"><Fingerprint size={20} /></div><div><strong>TrustTrace</strong><small>Agent Governance</small></div><button className="close-nav" onClick={() => setOpen(false)} aria-label="Close navigation"><X size={18} /></button></div><div className="tenant"><span className="tenant-dot" />Demo tenant <ChevronRight size={14} /></div><nav aria-label="Main navigation">{nav.map(item => { const Icon = item.icon; return <button key={item.id} className={page === item.id ? 'active' : ''} onClick={() => { navigate(item.id as Page); setOpen(false); }}><Icon size={17} />{item.label}</button>; })}</nav><div className="sidebar-foot"><div className="system-ok"><span />API facts are live</div><small>v0.1.0</small></div></aside><main className="main"><header className="topbar"><button className="menu-button" onClick={() => setOpen(true)} aria-label="Open navigation"><Menu size={21} /></button><div className="crumb">TrustTrace <ChevronRight size={15} /> <span>{nav.find(n => n.id === page)?.label || 'Detail'}</span></div><div className="top-actions"><button className="language-toggle" onClick={onLocaleChange} lang={locale === 'zh' ? 'en' : 'zh'}>{locale === 'zh' ? 'English' : '中文'}</button><span className="live-dot" />Real API <div className="avatar" aria-label="User account">TT</div></div></header><div className="content">{children}</div></main></div>; }

function Overview() { const state = useRemote(async () => { const [agents, approvals] = await Promise.all([client.listAgents(), client.listApprovals()]); return { agents: agents.items || [], approvals: approvals.items || [] }; }, { agents: fallbackAgents, approvals: fallbackApprovals }); if (state.status === 'loading') return <><Header title="Governance overview" subtitle="Server backed asset and approval summary." /><Loading /></>; const data = state.data!; const active = data.agents.filter(a => a.status === 'ACTIVE').length; const pending = data.approvals.filter(a => a.status === 'PENDING').length; return <><Header title="Governance overview" subtitle="Server backed asset and approval summary." action={<button className="outline-button" onClick={state.reload}><RefreshCw size={16} />Refresh</button>} /><Fallback show={state.fallback} />{state.error && <ErrorView error={state.error} />}<div className="stats-grid"><button className="stat-card" onClick={() => navigate('agents')}><div className="stat-icon purple"><Bot size={19} /></div><div className="stat-label">Registered agents</div><strong>{data.agents.length}</strong><small>From API</small><ArrowRight className="stat-arrow" size={16} /></button><button className="stat-card" onClick={() => navigate('agents')}><div className="stat-icon blue"><Activity size={19} /></div><div className="stat-label">Active agents</div><strong>{active}</strong><small>status = ACTIVE</small><ArrowRight className="stat-arrow" size={16} /></button><button className="stat-card" onClick={() => navigate('approvals')}><div className="stat-icon amber"><ListChecks size={19} /></div><div className="stat-label">Pending approvals</div><strong>{pending}</strong><small>From API</small><ArrowRight className="stat-arrow" size={16} /></button><div className="stat-card unavailable"><div className="stat-icon red"><ShieldAlert size={19} /></div><div className="stat-label">Risk events</div><strong>-</strong><small>Endpoint unavailable in current contract</small></div></div><div className="overview-grid"><Panel title="Agent assets" eyebrow="SERVER DATA"><div className="agent-mini-list">{data.agents.map(agent => <button key={agent.id} className="agent-mini" onClick={() => navigate('agent', agent.id)}><div className="agent-avatar"><Bot size={17} /></div><div><strong>{agent.name}</strong><small>{agent.agentKey} 路 v{agent.version}</small></div><Risk value={agent.riskLevel} /><span className="online"><i />{agent.status}</span></button>)}{!data.agents.length && <Empty label="No agents returned by server" />}</div></Panel><Panel title="Approval inbox" eyebrow="SERVER DATA" action={<button className="text-button" onClick={() => navigate('approvals')}>Open queue <ArrowRight size={14} /></button>}><div className="event-list">{data.approvals.slice(0, 4).map(approval => <button className="event-row" key={approval.id} onClick={() => navigate('approval', approval.id)}><span className="severity high" /><div><strong>{approval.toolCallId}</strong><small>{approval.requestedBy} 路 {fmt(approval.requestedAt)}</small></div><Status tone={approval.status === 'PENDING' ? 'warning' : 'success'}>{approval.status}</Status></button>)}{!data.approvals.length && <Empty label="No approvals returned by server" />}</div></Panel></div></>; }

function Agents({ onDetail }: { onDetail: (id: string) => void }) { const state = useRemote(() => client.listAgents().then(result => result.items || []), fallbackAgents); const [query, setQuery] = useState(''); if (state.status === 'loading') return <><Header title="Agent directory" subtitle="Server registered Agent assets." /><Loading /></>; const list = (state.data || []).filter(agent => `${agent.name}${agent.agentKey}`.toLowerCase().includes(query.toLowerCase())); return <><Header title="Agent directory" subtitle="Server registered Agent assets." /><Fallback show={state.fallback} />{state.error && <ErrorView error={state.error} />}<div className="toolbar"><div className="search"><Search size={16} /><input aria-label="Search agents" placeholder="Search name or key" value={query} onChange={event => setQuery(event.target.value)} /></div></div><Panel title={`${list.length} agents`} eyebrow="SERVER AGENTS"><div className="table-wrap"><table><thead><tr><th>Agent</th><th>Version</th><th>Status</th><th>Risk</th><th>Real ID</th><th /></tr></thead><tbody>{list.map(agent => <tr key={agent.id} onClick={() => onDetail(agent.id)}><td><div className="table-agent"><div className="agent-avatar"><Bot size={16} /></div><div><strong>{agent.name}</strong><small>{agent.agentKey}</small></div></div></td><td><code>v{agent.version}</code></td><td><Status tone={agent.status === 'ACTIVE' ? 'success' : 'neutral'}>{agent.status}</Status></td><td><Risk value={agent.riskLevel} /></td><td><code>{agent.id}</code></td><td><ChevronRight size={17} /></td></tr>)}</tbody></table>{!list.length && <Empty label="No matching agents returned by server" />}</div></Panel></>; }

function AgentDetail({ id, onBack }: { id?: string; onBack: () => void }) { const agentState = useRemote(() => id ? client.getAgent(id) : Promise.reject(new ApiError('Missing Agent ID')), null, [id]); const toolsState = useRemote(() => client.listTools().then(result => result.items || []), null); if (agentState.status === 'loading' || toolsState.status === 'loading') return <><button className="back-button" onClick={onBack}>Back to agents</button><Loading /></>; const agent = agentState.data; const tools = toolsState.data || []; return <><button className="back-button" onClick={onBack}>Back to agents</button><Header title={agent?.name || 'Agent detail'} subtitle={agent?.description || 'Server Agent detail'} /><Fallback show={agentState.fallback || toolsState.fallback} />{agentState.error && <ErrorView error={agentState.error} />}{toolsState.error && <ErrorView error={toolsState.error} />}{agent && <div className="detail-grid"><Panel title="Agent profile" eyebrow="SERVER AGENT"><div className="profile-head"><div className="profile-icon"><Bot size={26} /></div><div><strong>{agent.agentKey}</strong><span>Real ID 路 {agent.id}</span></div><Status tone={agent.status === 'ACTIVE' ? 'success' : 'neutral'}>{agent.status}</Status></div><div className="info-grid"><div><small>Risk</small><Risk value={agent.riskLevel} /></div><div><small>Version</small><b>v{agent.version}</b></div><div><small>Created</small><b>{fmt((agent as Agent & { createdAt?: string }).createdAt)}</b></div><div><small>Content hash</small><code>{agent.contentHash || '-'}</code></div></div></Panel><Panel title="Tool inventory" eyebrow="SERVER TOOLS"><div className="tool-list">{tools.map(tool => <div className="tool-row" key={tool.id}><div className="tool-icon"><SlidersHorizontal size={15} /></div><div><strong>{tool.name}</strong><small>{tool.toolKey} 路 Real ID {tool.id}</small></div><Risk value={tool.riskLevel} /><ChevronRight size={16} /></div>)}{!tools.length && <Empty label="No tools returned by server" />}</div></Panel></div>}</>; }

const scenarioNames = ['Controlled retrieval', 'Production change', 'Expense posting'];
function Policy() { const resources = useRemote(async () => { const [agents, tools] = await Promise.all([client.listAgents(), client.listTools()]); return { agents: agents.items || [], tools: tools.items || [] }; }, { agents: fallbackAgents, tools: fallbackTools }); const [selected, setSelected] = useState(0); const [result, setResult] = useState<{ decisionId: string; action: DecisionAction; riskScore: number; policyVersion: string; reasons: string[]; approvalId?: string; decidedAt?: string; requestId?: string; context?: { sessionId: string; traceId: string; spanId: string } } | null>(null); const [submitError, setSubmitError] = useState<ApiError>(); const [submitting, setSubmitting] = useState(false); const data = resources.data; const agent = data?.agents[0]; const tool = data?.tools[Math.min(selected, (data?.tools.length || 1) - 1)]; const input = selected === 0 ? { documentId: 'finance-budget-2026', classification: 'CONFIDENTIAL' } : selected === 1 ? { service: 'payment-api', environment: 'production' } : { amount: 28600, currency: 'CNY', costCenter: 'CC-204' }; const submit = async () => { setSubmitError(undefined); setResult(null); if (resources.fallback) { setResult({ decisionId: 'demo-decision', requestId: 'demo-request', action: selected === 0 ? 'DENY' : 'REQUIRE_APPROVAL', riskScore: selected === 0 ? .92 : .84, policyVersion: 'demo-policy', reasons: ['Demo fallback: backend unavailable, no real decision was submitted'], decidedAt: new Date().toISOString() }); return; } if (!agent || !tool) { setSubmitError(new ApiError('No Agent or Tool is available from the server')); return; } setSubmitting(true); try { const session = await client.createSession(agent.id); const trace = await client.ingestTrace(session.id, agent.id); sessionStorage.setItem('trusttrace.lastTraceId', trace.traceId); const decision = await client.evaluate({ traceId: trace.traceId, spanId: trace.spanId, agentId: agent.id, toolId: tool.id, input, context: { scenario: scenarioNames[selected] } }); setResult({ ...decision, context: { sessionId: session.id, traceId: trace.traceId, spanId: trace.spanId } }); } catch (error) { setSubmitError(error instanceof ApiError ? error : new ApiError('Decision request failed')); } finally { setSubmitting(false); } }; if (resources.status === 'loading') return <><Header title="Policy decision workbench" subtitle="Load real Agent and Tool resources before creating a Session and Trace." /><Loading label="Loading Agent and Tool resources..." /></>; return <><Header title="Policy decision workbench" subtitle="Create real Session and Trace resources, then submit a policy request." /><Fallback show={resources.fallback} />{resources.error && <ErrorView error={resources.error} />}<div className="policy-layout"><Panel title="Scenario" eyebrow="SERVER CONTEXT"><div className="scenario-list">{scenarioNames.map((name, index) => <button key={name} className={`scenario ${selected === index ? 'selected' : ''}`} onClick={() => { setSelected(index); setResult(null); }}><span className="scenario-num">0{index + 1}</span><div><strong>{name}</strong><small>Uses the currently loaded Agent and Tool</small></div><ChevronRight size={16} /></button>)}</div><div className="request-box"><div className="request-title"><span>REAL REQUEST CONTEXT</span><Status tone="neutral">Session and Trace created before submit</Status></div><pre>{JSON.stringify({ agentId: agent?.id || '-', toolId: tool?.id || '-', tool: tool?.toolKey || '-', input }, null, 2)}</pre><button className="primary-button full" onClick={submit} disabled={submitting}>{submitting ? <><RefreshCw className="spin" size={16} />Creating context...</> : <><ShieldCheck size={16} />Submit decision</>}</button>{submitError && <div className="inline-error"><AlertTriangle size={15} />{submitError.message}{submitError.requestId && <code>request_id: {submitError.requestId}</code>}</div>}</div></Panel><Panel title="Decision result" eyebrow="SERVER RESPONSE"><div className="result-area">{!result ? <div className="result-placeholder"><Gauge size={30} /><strong>Waiting for server response</strong><span>The request uses real Agent, Tool, Session and Trace IDs</span></div> : <><div className="result-action"><Action value={result.action} /><span>Risk score <b>{Math.round(result.riskScore * 100)} / 100</b></span></div><div className="reason-list"><h3>Reasons from server</h3>{result.reasons.map(reason => <div key={reason}><AlertTriangle size={15} />{reason}</div>)}</div><div className="result-meta"><div><small>Decision ID</small><code>{result.decisionId}</code></div><div><small>Policy version</small><code>{result.policyVersion}</code></div><div><small>Request ID</small><code>{result.requestId || 'Header did not include one'}</code></div><div><small>Approval ID</small><code>{result.approvalId || '-'}</code></div><div><small>Session ID</small><code>{result.context?.sessionId || '-'}</code></div><div><small>Trace ID</small><code>{result.context?.traceId || '-'}</code></div></div>{result.approvalId && <div className="approval-callout"><ListChecks size={17} /><span>Server created an approval request</span><button className="text-button" onClick={() => navigate('approvals')}>Open <ArrowRight size={14} /></button></div>}</>}</div></Panel></div></>; }

function approvalLabel(status: string) { return status === 'PENDING' ? 'Pending' : status === 'APPROVED' ? 'Approved' : status === 'REJECTED' ? 'Rejected' : status === 'EXPIRED' ? 'Expired' : status; }
function Approvals({ detailId, onDetail }: { detailId?: string; onDetail: (id: string) => void }) { const state = useRemote(() => client.listApprovals(), { items: fallbackApprovals }); const [filter, setFilter] = useState('PENDING'); if (detailId) return <ApprovalDetail id={detailId} onBack={() => navigate('approvals')} />; if (state.status === 'loading') return <><Header title="Approval queue" subtitle="Read server approval requests." /><Loading /></>; const items = (state.data?.items || []).filter(item => filter === 'ALL' || item.status === filter); return <><Header title="Approval queue" subtitle="Server status is the source of truth." action={<button className="outline-button" onClick={state.reload}><RefreshCw size={16} />Refresh</button>} /><Fallback show={state.fallback} />{state.error && <ErrorView error={state.error} />}<div className="queue-tabs">{[['PENDING', 'Pending'], ['APPROVED', 'Approved'], ['REJECTED', 'Rejected'], ['ALL', 'All']].map(([key, label]) => <button className={filter === key ? 'active' : ''} key={key} onClick={() => setFilter(key)}>{label}<b>{key === 'ALL' ? state.data?.items.length || 0 : (state.data?.items || []).filter(item => item.status === key).length}</b></button>)}</div><Panel title={`${items.length} approval requests`} eyebrow="SERVER APPROVALS"><div className="approval-cards">{items.map(approval => <button className="approval-card" key={approval.id} onClick={() => onDetail(approval.id)}><div className="approval-card-head"><span className="warning-icon"><Clock3 size={17} /></span><div><strong>{approval.toolCallId}</strong><small>Real ID 路 {approval.id} 路 {fmt(approval.requestedAt)}</small></div><Status tone={approval.status === 'PENDING' ? 'warning' : 'success'}>{approvalLabel(approval.status)}</Status></div><div className="approval-summary"><div><small>Requester</small><b>{approval.requestedBy}</b></div><div><small>Target</small><b>{display(approval.target)}</b></div><div><small>Expires</small><b>{fmt(approval.expiresAt)}</b></div></div><div className="approval-reason"><AlertTriangle size={15} />{approval.riskReason || 'No risk reason returned by server'}</div><div className="approval-card-foot"><span>Policy {approval.policyVersion || '-'}</span><ChevronRight size={17} /></div></button>)}</div>{!items.length && <Empty label="No approval requests returned by server" />}</Panel></>; }
function ApprovalDetail({ id, onBack }: { id: string; onBack: () => void }) { const state = useRemote(() => client.getApproval(id), fallbackApprovals[0] || null, [id]); const [approval, setApproval] = useState<Approval | null>(null); const [reason, setReason] = useState(''); const [busy, setBusy] = useState(false); const [actionError, setActionError] = useState<ApiError>(); useEffect(() => { setApproval(state.data); }, [state.data]); const decide = async (decision: 'APPROVED' | 'REJECTED') => { if (!reason.trim()) { setActionError(new ApiError('A non-empty reason is required')); return; } setBusy(true); setActionError(undefined); try { await client.decideApproval(id, decision, reason.trim()); const refreshed = await client.getApproval(id); setApproval(refreshed); setReason(''); } catch (error) { setActionError(error instanceof ApiError ? error : new ApiError('Approval request failed')); } finally { setBusy(false); } }; if (state.status === 'loading') return <><button className="back-button" onClick={onBack}>Back to queue</button><Loading /></>; return <><button className="back-button" onClick={onBack}>Back to queue</button><Header title="Approval detail" subtitle="All fields below come from the server approval object." /><Fallback show={state.fallback} />{state.error && <ErrorView error={state.error} />}{approval && <><div className="detail-grid approval-detail"><Panel title="Request context" eyebrow="SERVER APPROVAL"><div className="approval-big"><div className="warning-icon large"><Clock3 size={23} /></div><div><h3>{approval.toolCallId}</h3><p><Status tone={approval.status === 'PENDING' ? 'warning' : approval.status === 'APPROVED' ? 'success' : 'danger'}>{approvalLabel(approval.status)}</Status> 路 Real ID {approval.id}</p></div></div><div className="info-grid six"><div><small>Requester</small><b>{approval.requestedBy}</b></div><div><small>Action</small><b>{approval.action || "-"}</b></div><div><small>Required approvals</small><b>{approval.requiredApprovals ?? "-"}</b></div><div><small>Current approver count</small><b>{approval.currentApproverCount ?? approval.currentApprovalCount ?? approval.approvalCount ?? (approval.approvers ? approval.approvers.length : "-")}</b></div><div><small>Execution status</small><b>{approval.executionStatus || "-"}</b></div><div><small>Expires</small><b>{fmt(approval.expiresAt)}</b></div><div><small>Tool call ID</small><code>{approval.toolCallId}</code></div><div><small>Requested</small><b>{fmt(approval.requestedAt)}</b></div><div><small>Decided by</small><b>{approval.decidedBy || "-"}</b></div></div><div className="reason-panel"><div className="eyebrow">RISK REASON</div><p>{approval.riskReason || 'No risk reason returned by server'}</p></div></Panel><Panel title="Target and parameters" eyebrow="SERVER TARGET"><pre className="payload-json">{display(approval.target)}</pre><div className="sensitive-note"><ShieldCheck size={15} />Values shown here are server response fields</div></Panel></div>{actionError && <div className="inline-error"><AlertTriangle size={15} />{actionError.message}{actionError.requestId && <code>request_id: {actionError.requestId}</code>}</div>}{approval.status === 'PENDING' && <div className="decision-bar"><div><strong>Make a decision</strong><span>A non-empty reason is required</span></div><div className="decision-actions"><input value={reason} onChange={event => setReason(event.target.value)} placeholder="Decision reason" aria-label="Decision reason" /><button className="reject-button" disabled={busy || !reason.trim()} onClick={() => decide('REJECTED')}><XCircle size={16} />Reject</button><button className="approve-button" disabled={busy || !reason.trim()} onClick={() => decide('APPROVED')}><Check size={16} />Approve</button></div></div>}</>}</>; }

function EventIcon({ type }: { type: string }) { const C = type.includes('POLICY') ? ShieldCheck : type.includes('APPROVAL') ? ListChecks : type.includes('SPAN') ? Activity : Gauge; return <C size={15} />; }
function Timeline({ events }: { events: TimelineEvent[] }) { return <div className="timeline">{events.map((event, index) => <div className="timeline-item" key={`${event.sequenceNo}-${event.eventType}`}><div className={`timeline-dot ${event.eventType.toLowerCase()}`}><EventIcon type={event.eventType} /></div>{index < events.length - 1 && <div className="timeline-line" />}<div className="timeline-content"><div className="timeline-head"><div><strong>{event.eventType}</strong><span>#{String(event.sequenceNo).padStart(2, '0')} 路 {fmt(event.occurredAt)}</span></div><Status tone="success">Recorded</Status></div><div className="timeline-summary">{Object.entries(event.summary || {}).map(([key, value]) => <span key={key}><small>{key}</small>{display(value)}</span>)}</div><div className="hash"><Fingerprint size={12} />{event.eventHash}<span>Server event</span></div></div></div>)}{!events.length && <Empty label="No events returned by server" />}</div>; }
function Trace({ evidence = false }: { evidence?: boolean }) { const [traceId, setTraceId] = useState(() => window.location.hash.split('/')[1] || sessionStorage.getItem('trusttrace.lastTraceId') || ''); const [loadStatus, setLoadStatus] = useState<'idle' | 'loading' | 'success' | 'empty' | 'error'>('idle'); const [events, setEvents] = useState<TimelineEvent[]>([]); const [loadError, setLoadError] = useState<ApiError>(); const [verification, setVerification] = useState<{ status: 'idle' | 'loading' | 'success' | 'invalid' | 'error' | 'empty'; result?: Verification; error?: ApiError }>({ status: 'idle' }); const load = async () => { if (!traceId.trim()) { setLoadStatus('idle'); return; } setLoadStatus('loading'); setLoadError(undefined); try { const result = await client.timeline(traceId.trim()); setEvents(result.items || []); setLoadStatus(result.items?.length ? 'success' : 'empty'); } catch (error) { setLoadStatus('error'); setLoadError(error instanceof ApiError ? error : new ApiError('Trace request failed')); } }; const verify = async () => { if (!traceId.trim()) { setVerification({ status: 'empty' }); return; } setVerification({ status: 'loading' }); try { const result = await client.verify(traceId.trim()); setVerification({ status: result.checkedEvents === 0 ? 'empty' : result.valid ? 'success' : 'invalid', result }); } catch (error) { setVerification({ status: 'error', error: error instanceof ApiError ? error : new ApiError('Verification request failed') }); } }; return <><Header title={evidence ? 'Audit evidence' : 'Trace timeline'} subtitle="Load server events and keep verification states separate from event loading." action={<button className="outline-button" onClick={() => { void verify(); }}><Fingerprint size={16} />Verify hash chain</button>} />{evidence && <div className="evidence-hero"><div className="evidence-icon"><FileCheck2 size={25} /></div><div><h2>Evidence verification</h2><p>Enter a server Trace ID to load and verify.</p></div><div className="evidence-input"><input value={traceId} onChange={event => setTraceId(event.target.value)} aria-label="Trace ID" placeholder="Server Trace ID" /><button className="primary-button" onClick={() => { void load(); void verify(); }} disabled={loadStatus === 'loading' || verification.status === 'loading'}><Fingerprint size={16} />Load and verify</button></div></div>}{!evidence && <div className="trace-toolbar"><div className="search"><Search size={16} /><input value={traceId} onChange={event => setTraceId(event.target.value)} onKeyDown={event => { if (event.key === 'Enter') void load(); }} placeholder="Paste server Trace ID" aria-label="Trace ID" /></div><button className="outline-button" onClick={() => void load()}><RefreshCw size={16} />Load trace</button></div>}{verification.status === 'loading' && <div className="verify-banner verifying"><RefreshCw className="spin" size={20} /><div><strong>Verification in progress</strong><span>Waiting for server result</span></div></div>}{verification.status === 'success' && verification.result && <VerificationBanner result={verification.result} />}{verification.status === 'invalid' && <VerificationFailure result={verification.result} />}{verification.status === 'error' && <VerificationError error={verification.error} />}{verification.status === 'empty' && <VerificationEmpty result={verification.result} />}{loadStatus === 'idle' && <Empty label="Enter a server Trace ID and load it" />}{loadStatus === 'loading' && <Loading label="Loading trace events..." />}{loadStatus === 'error' && <ErrorView error={loadError} />}{loadStatus === 'empty' && <Empty label="Server returned no events for this Trace" />}{(loadStatus === 'success' || loadStatus === 'empty') && <Panel title={`${events.length} events`} eyebrow="SERVER TIMELINE"><Timeline events={events} /></Panel>}{evidence && (loadStatus === 'success' || loadStatus === 'empty') && <Panel title="Evidence manifest" eyebrow="SERVER DATA"><div className="manifest"><div><small>Trace ID</small><code>{traceId}</code></div><div><small>Event count</small><b>{events.length}</b></div><div><small>First hash</small><code>{verification.result?.firstHash || events[0]?.eventHash || '-'}</code></div><div><small>Last hash</small><code>{verification.result?.lastHash || events[events.length - 1]?.eventHash || '-'}</code></div><div><small>Broken sequence</small><span>{verification.result?.brokenAtSequence ?? '-'}</span></div><div><small>Request ID</small><code>{verification.result?.requestId || verification.error?.requestId || '-'}</code></div></div></Panel>}</>; }
function VerificationBanner({ result }: { result: Verification }) { return <div className="verify-banner"><ShieldCheck size={20} /><div><strong>Hash chain valid</strong><span>Checked {result.checkedEvents} events 路 first {result.firstHash || '-'} 路 last {result.lastHash || '-'}</span></div><code>{result.requestId || 'request_id unavailable'}</code></div>; }
function VerificationFailure({ result }: { result?: Verification }) { return <div className="verify-banner verification-failure"><XCircle size={20} /><div><strong>Hash chain invalid</strong><span>Broken at sequence {result?.brokenAtSequence ?? "-"} · checked {result?.checkedEvents ?? 0} events · first {result?.firstHash || "-"} · last {result?.lastHash || "-"}</span></div><code>{result?.requestId || "request_id unavailable"}</code></div>; }
function VerificationError({ error }: { error?: ApiError }) { return <div className="verify-banner verification-failure"><AlertTriangle size={20} /><div><strong>Verification request error</strong><span>{error?.message || "The verification request failed"}</span></div><code>{error?.requestId || "request_id unavailable"}</code></div>; }
function VerificationEmpty({ result }: { result?: Verification }) { return <div className="verify-banner verifying"><Activity size={20} /><div><strong>No evidence events</strong><span>checkedEvents: {result?.checkedEvents ?? 0} · firstHash: {result?.firstHash || "-"} · lastHash: {result?.lastHash || "-"} · brokenAtSequence: {result?.brokenAtSequence ?? "-"}</span></div><code>{result?.requestId || "request_id unavailable"}</code></div>; }
function Events() { return <><Header title="Risk events" subtitle="The current API contract does not expose a risk event query endpoint." /><Empty label="No server risk event data is available" /></>; }
export default function App() { const [page, setPage] = useState<Page>(pageFromHash()); const [locale, setLocale] = useState<Locale>(() => localStorage.getItem('trusttrace.locale') === 'en' ? 'en' : 'zh'); const [param, setParam] = useState(() => decodeURIComponent(window.location.hash.split('/')[1] || '')); useEffect(() => { const handler = () => { setPage(pageFromHash()); setParam(decodeURIComponent(window.location.hash.split('/')[1] || '')); }; window.addEventListener('hashchange', handler); return () => window.removeEventListener('hashchange', handler); }, []); useEffect(() => { document.documentElement.lang = locale === 'zh' ? 'zh-CN' : 'en'; const translate = (root: Node) => { const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT); let node: Node | null; while ((node = walker.nextNode())) localizeNode(node as Text, locale); if (root instanceof Element) localizeAttributes(root, locale); }; translate(document.body); const observer = new MutationObserver(records => records.forEach(record => { record.addedNodes.forEach(translate); if (record.type === 'characterData' && record.target instanceof Text) localizeNode(record.target, locale); })); observer.observe(document.body, { childList: true, characterData: true, subtree: true }); return () => observer.disconnect(); }, [locale]); let content: ReactNode = <Overview />; if (page === 'agents') content = <Agents onDetail={id => navigate('agent', id)} />; if (page === 'agent') content = <AgentDetail id={param} onBack={() => navigate('agents')} />; if (page === 'policy') content = <Policy />; if (page === 'approvals' || page === 'approval') content = <Approvals detailId={page === 'approval' ? param : undefined} onDetail={id => navigate('approval', id)} />; if (page === 'trace') content = <Trace />; if (page === 'events') content = <Events />; if (page === 'evidence') content = <Trace evidence />; return <Layout page={page} locale={locale} onLocaleChange={() => { const next = locale === 'zh' ? 'en' : 'zh'; localStorage.setItem('trusttrace.locale', next); setLocale(next); }}>{content}</Layout>; }








