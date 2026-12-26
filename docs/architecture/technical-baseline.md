# TrustTrace 技术架构与实施基线

## 1. 范围与架构原则

TrustTrace 面向企业 AI Agent 的行为治理、可验证审计和人工审批。基线目标是提供 Java 21、Spring Boot 3、PostgreSQL、Kafka、React、TypeScript 的可运行全栈产品。所有外部 LLM、向量库和通知服务都通过适配器接入，默认提供本地确定性演示适配器。

架构原则如下：

- 以租户为第一隔离边界。每个领域对象包含 `tenant_id`，服务层始终从认证上下文取得租户，不能接受客户端传入的租户作为授权依据。
- 写入优先保证审计完整性。Trace、Span、策略决定、审批和证据事件先落 PostgreSQL，再异步发布 Kafka，发布失败进入可靠重试队列。
- 事件不可变。审计事件以规范 JSON 计算 SHA-256，按租户和 Trace 形成 `previous_hash` 链，校验结果可复现。
- 查询和治理解耦。追踪采集、策略判断、审批和证据校验通过内部端口及事件协议协作，避免 UI 直接依赖存储细节。
- 能力可替换。LLM、embedding、检索、通知和对象存储均使用 Spring 接口适配器，本地演示不要求付费账号或公网服务。
- 默认拒绝高风险动作。策略服务不可用时，高风险工具调用进入审批或拒绝状态，不能静默放行。

### 假设

1. 单个部署实例服务多个企业租户，租户规模从数十到数百，单租户日均 Trace 不超过一千万 Span。超出该量级时将 Trace/Span 分区或迁移到专用分析存储。
2. API 使用 OIDC/OAuth 2.1 JWT。开发环境允许本地 Keycloak 或固定演示 JWT，生产环境的 IdP 由部署方提供。
3. PostgreSQL 16、Kafka 3.7、Redis 7（可选）和 MinIO（可选）可通过 Docker Compose 启动。Redis 只用于短期缓存和限流，不能作为审计事实源。
4. 客户端传入的时间统一按 ISO-8601 UTC 处理。数据库审计时间使用 `timestamptz`。
5. 默认证据保留 7 年，具体保留期、数据驻留区域和是否允许跨租户运营支持由产品负责人确认。

### 需要产品负责人确认的决策

- 高风险工具的风险等级、审批人匹配规则、超时后的默认动作和紧急破窗授权是否按租户配置。
- Agent、Tool、Policy 的版本是仅允许不可变发布，还是允许同一逻辑 ID 的原地修改。基线按版本不可变设计。
- 是否需要将敏感字段脱敏后再保存原始输入，以及哪些字段可由租户管理员配置为敏感字段。
- 证据导出是否需要法律保全格式、签名服务或外部时间戳服务。基线提供哈希链和导出清单，不假设外部公证服务。
- 跨区域复制、单租户密钥（BYOK）和每租户 Kafka topic 是否属于第一阶段范围。

## 2. 模块边界与部署拓扑

### 模块边界

| 模块 | 职责 | 持久化/依赖 | 对外端口 |
|---|---|---|---|
| API Gateway | TLS、JWT 校验、请求 ID、限流、路由 | 无状态 | REST `/api/v1` |
| Control Plane | Agent、Tool、Policy、租户配置和版本管理 | PostgreSQL | REST |
| Trace Ingest | 接收会话、Trace、Span 和批量遥测，校验 schema 与幂等键 | PostgreSQL、Kafka | REST，内部事件 |
| Governance Engine | 依据策略计算允许、审批、拒绝和风险分 | PostgreSQL、Kafka | REST，事件消费者 |
| Approval | 审批请求、授权决策、过期和审计记录 | PostgreSQL、Kafka | REST |
| Evidence | 事件规范化、哈希链、证据包导出和校验 | PostgreSQL、MinIO 可选 | REST |
| Query/Timeline | 按租户和授权范围分页查询会话、Trace、时间线和风险 | PostgreSQL 只读连接 | REST |
| Event Relay | 事务 outbox 发布 Kafka，管理重试与死信 | PostgreSQL、Kafka | 内部 |
| Web Console | React + TypeScript 展示控制台、时间线、审批和校验结果 | 浏览器状态 | REST |

模块通过 Java 包级别接口隔离。领域模块不得直接调用其他模块的 repository，跨模块写操作使用应用服务端口，跨进程通知使用版本化事件。Trace Ingest 可以调用 Governance Engine 的同步判定端口以阻止工具执行，同时将结果发布为异步事件。

### 部署拓扑

```mermaid
flowchart LR
  UI[React Console] --> GW[API Gateway]
  SDK[Agent SDK / OpenTelemetry] --> GW
  GW --> CP[Control Plane]
  GW --> TI[Trace Ingest]
  GW --> Q[Query / Timeline]
  GW --> AP[Approval]
  GW --> EV[Evidence]
  TI --> PG[(PostgreSQL 16)]
  CP --> PG
  Q --> PG
  AP --> PG
  EV --> PG
  TI --> K[(Kafka)]
  AP --> K
  K --> GE[Governance Engine]
  K --> ER[Event Relay / Consumers]
  GE --> PG
  ER --> K
  EV -. optional .-> M[(MinIO)]
  GE --> AD[LLM / Retrieval / Tool Adapters]
```

生产环境 API、Control Plane、Trace Ingest、Governance、Approval、Evidence、Query 为可独立水平扩展的 Spring Boot 进程。每个进程使用相同的 `tenant_id` 授权中间件。Kafka 采用 3 broker（生产）或单 broker（本地），PostgreSQL 采用主库加备库，MinIO 仅保存大对象，数据库保存内容哈希和引用。

## 3. PostgreSQL 领域模型

所有表都包含 `id uuid primary key`、`tenant_id uuid not null`、`created_at timestamptz not null`、`updated_at timestamptz not null`、`version bigint not null`（只读事件表除外）。在生产数据库启用 Row-Level Security，策略使用 `current_setting('app.tenant_id')`。主键、唯一键和索引应把 `tenant_id` 放在前面，避免跨租户碰撞和全表扫描。

### 控制面实体

| 表 | 关键字段与约束 | 关系 |
|---|---|---|
| `agents` | `agent_key`、`name`、`description`、`status`、`owner_subject` | 一个 Agent 有多个版本 |
| `agent_versions` | `agent_id`、`version_label`、`manifest_json`、`content_hash`、`published_at` | `(tenant_id, agent_id, version_label)` 唯一 |
| `tools` | `tool_key`、`name`、`risk_level`、`endpoint_ref`、`input_schema_json`、`output_schema_json` | 工具逻辑标识 |
| `tool_versions` | `tool_id`、`version_label`、`definition_json`、`content_hash`、`status` | 发布后不可变 |
| `policies` | `policy_key`、`name`、`priority`、`status`、`default_action` | 一个策略有多个版本 |
| `policy_versions` | `policy_id`、`version_label`、`rule_json`、`content_hash` | CEL/JSON 规则的规范表示 |
| `policy_bindings` | `policy_version_id`、`agent_id`/`tool_id`、`scope_json` | 绑定目标二选一，数据库 CHECK 约束 |

### 运行与审计实体

| 表 | 关键字段与约束 | 关系 |
|---|---|---|
| `sessions` | `session_key`、`subject`、`agent_version_id`、`started_at`、`ended_at`、`status` | 一个会话含多个 Trace |
| `traces` | `trace_id`、`session_id`、`root_span_id`、`started_at`、`ended_at`、`status`、`metadata_json` | `(tenant_id, trace_id)` 唯一 |
| `spans` | `span_id`、`trace_id`、`parent_span_id`、`kind`、`name`、`start_at`、`end_at`、`status`、`attributes_json`、`sequence_no` | `(tenant_id, trace_id, sequence_no)` 唯一 |
| `model_calls` | `span_id`、`provider`、`model`、`request_hash`、`prompt_tokens`、`completion_tokens`、`input_ref`、`output_ref` | Span 的一对一扩展 |
| `retrievals` | `span_id`、`index_name`、`query_hash`、`top_k`、`documents_json`、`retrieval_hash` | Span 的一对一扩展 |
| `tool_calls` | `span_id`、`tool_version_id`、`input_hash`、`output_hash`、`decision`、`approval_id`、`error_code` | Span 的一对一扩展 |
| `policy_decisions` | `trace_id`、`span_id`、`policy_version_id`、`action`、`risk_score`、`reasons_json`、`decision_hash` | 每次治理判定一行 |
| `approvals` | `approval_key`、`tool_call_id`、`requested_by`、`status`、`expires_at`、`decided_by`、`decision_reason` | 状态机见下文 |
| `risk_events` | `event_key`、`trace_id`、`span_id`、`severity`、`category`、`status`、`details_json` | 风险可指派、关闭 |
| `evidence_events` | `event_id`、`trace_id`、`event_type`、`sequence_no`、`canonical_json`、`event_hash`、`previous_hash`、`occurred_at` | `(tenant_id, trace_id, sequence_no)` 唯一 |
| `evidence_manifests` | `trace_id`、`first_hash`、`last_hash`、`event_count`、`manifest_hash`、`generated_at` | 导出/校验摘要 |
| `outbox_events` | `event_id`、`aggregate_type`、`aggregate_id`、`event_type`、`payload_json`、`event_hash`、`status`、`attempts`、`next_attempt_at` | 与业务事务同库提交 |
| `idempotency_keys` | `key`、`request_hash`、`response_status`、`response_json`、`expires_at` | `(tenant_id, key, route)` 唯一 |

JSON 字段使用 JSONB，并在写入边界按版本 schema 校验。`spans`、`evidence_events`、`outbox_events` 按月分区，保留期结束后按租户执行归档/删除任务。对 `sessions`、`traces`、`spans`、`risk_events` 建立 `tenant_id + created_at`、`tenant_id + status` 索引，对时间线建立 `tenant_id + trace_id + sequence_no` 索引。

### 状态与一致性

- Span 状态为 `RUNNING`、`OK`、`ERROR`、`CANCELLED`。重复上报同一 `(tenant_id, trace_id, span_id)` 时，只有相同 `request_hash` 的重试可返回原结果，冲突请求返回 `409 IDEMPOTENCY_CONFLICT`。
- 审批状态为 `PENDING`、`APPROVED`、`REJECTED`、`EXPIRED`、`CANCELLED`。状态迁移使用 `version` 乐观锁，过期由定时任务和读取时双重检查完成。
- 业务行和 outbox 行在一个数据库事务内提交。Relay 使用 Kafka producer 幂等模式，消息 key 为 `tenant_id:aggregate_id`。消费者以 `event_id` 去重，处理成功后提交 offset。

## 4. 数据流与事件协议

### 会话与工具调用数据流

1. Agent SDK 通过 `POST /sessions` 创建或复用会话，获得 `sessionId` 和追踪上下文。
2. SDK 发送 Trace/Span。Trace Ingest 校验租户、Agent 版本、父子关系、顺序和大小限制，事务写入并创建 outbox 事件。
3. 工具调用开始前，SDK 发送工具输入摘要。Governance Engine 读取已发布策略和工具风险等级，返回 `ALLOW`、`REQUIRE_APPROVAL` 或 `DENY`，并写入 `policy_decisions`。
4. `ALLOW` 可继续执行。`REQUIRE_APPROVAL` 创建 Approval 并返回 `202`，SDK 持轮询或接收 webhook。`DENY` 不执行工具，生成风险事件。
5. 模型调用和检索 Span 保存结构化计量及内容哈希。原始内容按租户配置选择数据库加密字段或 MinIO 对象，查询返回引用和脱敏摘要。
6. Evidence 模块将业务事件规范化，按 Trace 的 `sequence_no` 追加哈希链。查询方可调用证据校验接口得到每一段的断点信息。

### 事件封装

Kafka 事件统一使用如下 envelope，`data` 的 schema 由 `event_type` 和 `schema_version` 决定：

```json
{
  "event_id": "018f5b6a-7f0f-7b7d-9c73-7d9fb6c1b2aa",
  "event_type": "trace.span.recorded",
  "schema_version": 1,
  "tenant_id": "7f8e5b9a-7f25-4b9b-98f5-9e083d1c1a01",
  "aggregate_type": "trace",
  "aggregate_id": "2d1e8b4d-c2b4-4e9a-b5c4-fcd3cd2f9f3c",
  "occurred_at": "2026-01-01T00:00:00Z",
  "producer": "trace-ingest",
  "idempotency_key": "trace:...:span:...:v1",
  "payload_hash": "sha256:...",
  "data": {}
}
```

规范化规则为 UTF-8、字段名按字典序、无空白、数字使用 JSON 标准表示、时间使用 UTC `Z`。`payload_hash = SHA-256(canonical(data))`。证据事件的 `event_hash = SHA-256(tenant_id + trace_id + sequence_no + event_type + payload_hash + previous_hash)`，哈希输入使用长度前缀编码避免拼接歧义。链首的 `previous_hash` 为 64 个零字符。

### Kafka topic

| Topic | 生产者 | 消费者 | Key / 语义 |
|---|---|---|---|
| `trusttrace.trace.v1` | Trace Ingest | Evidence、Query 索引 | `tenant_id:trace_id`，有序追加 |
| `trusttrace.governance.v1` | Governance | Approval、Evidence、通知 | `tenant_id:tool_call_id` |
| `trusttrace.approval.v1` | Approval | Governance、Evidence、通知 | `tenant_id:approval_id` |
| `trusttrace.evidence.v1` | Evidence | 导出、归档 | `tenant_id:trace_id` |
| `trusttrace.risk.v1` | Governance | 风险查询、通知 | `tenant_id:risk_event_id` |
| `trusttrace.dlq.v1` | 各消费者 | 运维重放工具 | 原始 key，保留失败原因 |

Topic 默认 12 分区、保留 7 天，生产按吞吐调节。不能保证跨 topic 全局顺序，只保证同一 key 的分区内顺序。重放工具必须保留原 `event_id`，消费者幂等表确保重放不产生重复事实。

## 5. 租户隔离、认证与权限

JWT 的 `sub`、`tenant_id`、`roles`、`scopes` 由可信 IdP 签发。Gateway 校验 issuer、audience、签名、过期时间和 token 类型。服务从安全上下文取得 `tenant_id`，设置 PostgreSQL session variable 后再访问数据库。后台任务使用每租户 service identity，不允许使用全局超级用户绕过 RLS。

权限采用 RBAC 加资源范围：

| 角色 | 典型 scope |
|---|---|
| `tenant_admin` | `agent:write tool:write policy:write evidence:read approval:decide` |
| `operator` | `agent:read tool:read trace:read evidence:read` |
| `reviewer` | `approval:read approval:decide risk:write` |
| `auditor` | `trace:read evidence:read evidence:verify` |
| `agent_runtime` | `session:write trace:write policy:check approval:read` |

每个 API 声明所需 scope。对象级校验确认 Agent、Tool、Trace、Approval 的 `tenant_id` 与上下文相同。敏感内容默认只返回 hash、长度和脱敏摘要，原文下载需要 `evidence:content:read`，并生成审计事件。管理员操作和审批决定始终生成不可变审计事件。

## 6. 本地开发与演示

推荐 Docker Compose 启动 PostgreSQL、Kafka、Kafka UI、Keycloak（可选）和 MinIO（可选），应用本身用 Gradle/Maven 和 npm 启动。默认 profile `local-demo` 包含以下适配器：

- `DeterministicChatModel` 根据固定 prompt hash 返回固定响应和 token 计数，不访问公网。
- `InMemoryOrPostgresRetriever` 使用项目内种子文档，返回固定 `document_id`、分数和内容 hash。
- `StubToolExecutor` 只执行 `echo`、`clock`、`fixture.lookup`，危险工具默认返回模拟结果。
- `ConsoleNotificationAdapter` 将审批通知写入日志，避免短信、邮件和付费 webhook。
- Keycloak 非必需。没有 IdP 时使用仅限本机的演示 JWT 配置，启动日志明确提示该模式不得用于生产。

种子数据包含一个 Agent、两个工具、一个允许策略、一个需审批策略和一条完整 Trace。前端可用健康检查、Agent/Tool 注册、会话追踪、时间线、策略判定、审批和证据校验走通演示路径。所有随机 ID 可由 `X-Demo-Seed` 派生，便于截图和自动化测试复现。

## 7. 分阶段实施顺序

1. **骨架与契约**：建立 OpenAPI 生成模型、错误处理、JWT 上下文、数据库迁移、健康检查和 Docker Compose。验收为本地零付费启动，前端可读取 readiness。
2. **控制面**：完成 Agent、Tool、Policy 版本、RBAC 和种子数据。验收为版本不可变、跨租户访问返回 404/403 且无数据泄漏。
3. **追踪闭环**：完成 Session、Trace、Span、模型调用、检索、工具调用写入及时间线分页。验收为重试幂等、父子关系校验和错误 Span 可查询。
4. **治理与审批**：实现策略 DSL、风险评分、审批状态机和工具执行门禁。验收为允许、审批、拒绝三条路径及并发决定测试通过。
5. **事件与证据**：实现 outbox、Kafka 消费者、哈希链、证据清单和校验。验收为宕机重试、乱序拒绝、重复重放不重复写入。
6. **前端和运维**：实现时间线、风险、审批、证据校验页面，接入指标、日志、告警和备份恢复演练。验收为完整演示和故障注入报告。

## 8. 测试策略

- 单元测试覆盖策略条件、风险计算、规范 JSON、哈希链、状态迁移、租户过滤和错误映射。
- Repository 集成测试使用 Testcontainers PostgreSQL，验证 RLS、唯一约束、分区、迁移和查询计划。
- Kafka 合约测试验证 envelope、schema version、分区 key、重复消费和 DLQ。OpenAPI contract test 验证请求/响应与示例。
- 端到端测试使用本地确定性适配器，走 Agent 注册到证据校验的完整路径。
- 并发测试覆盖相同幂等键、同一审批的双重决定、相同 Trace 的并发 Span、Kafka 重平衡和 outbox 重试。
- 安全测试覆盖伪造租户、越权对象 ID、过期 JWT、敏感字段回显、注入 payload 和证据篡改。
- 性能基线为持续写入 500 Span/s/实例、时间线 p95 小于 500ms（1 万 Span Trace 分页）和策略判断 p95 小于 100ms，不含外部 LLM。

## 9. 可观测性与故障恢复

应用使用 OpenTelemetry trace/span，日志采用 JSON 并携带 `request_id`、`tenant_id`（哈希化）、`trace_id`、`event_id` 和 `idempotency_key`，禁止记录 prompt、token 或工具密钥原文。核心指标包括请求延迟/错误率、Span 接收率、outbox backlog、Kafka consumer lag、策略判定延迟、审批等待时长、哈希校验失败数和 DLQ 数量。

PostgreSQL 每日全量备份、连续 WAL 归档，目标 RPO 5 分钟、RTO 60 分钟。Kafka 事件在保留期内可重放。应用无状态实例可滚动重启，消费者在处理事务提交后才提交 offset。outbox 采用指数退避并设置最大重试次数，失败进入 DLQ；修复后按 event_id 重放。检测到证据链断裂时冻结该 Trace 的导出，记录风险事件，保留原始行并从最近可信断点重新计算，禁止覆盖历史哈希。Redis、MinIO 不可用时，核心审计写入仍依赖 PostgreSQL，原文内容改为只保存摘要和哈希并标记 `content_unavailable`。

