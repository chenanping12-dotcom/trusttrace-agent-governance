# TrustTrace

TrustTrace 是面向企业 AI Agent 的运行时治理和可验证审计产品。它把 Agent、工具、策略、执行轨迹和人工审批关联起来，在工具真正产生副作用前给出 `ALLOW`、`REQUIRE_APPROVAL` 或 `DENY` 决策，并用证据哈希链支持事后核验。

## 当前仓库状态

当前交付包含本地运行入口、Compose 基础设施、环境变量模板和可重复演示脚本。Compose 默认只启动 PostgreSQL，因此开发机没有 Kafka 或真实 LLM 也可以准备本地依赖。当前工作区已包含 `backend/` 和 `frontend/`，`apps` profile 使用 Maven 和 Node 官方镜像挂载源码启动，不要求额外 Dockerfile。

README 与脚本按照 `docs/architecture/api-contract.yaml` 的 REST 契约编写。契约中未规定具体策略规则，因此演示脚本会把策略引擎返回的动作打印出来，并对四个固定场景的预期动作做检查。

## 产品价值

- 工具调用先经过策略判断，越权和高风险动作可以在下游执行前被阻断。
- 生产变更可以转为带参数快照的人工审批，批准结果与原始请求关联。
- 运行事件、策略版本、审批和结果使用同一个 trace 关联，便于审计调查。
- 证据事件按 trace 形成哈希链，可以重复验证事件是否被篡改。
- 本地演示使用确定性适配器和固定种子键，不需要云端 LLM、短信、邮件或 Kafka。

## 架构

```mermaid
flowchart LR
  U[React Web Console] --> A[TrustTrace API]
  SDK[Agent SDK or demo script] --> A
  A --> PG[(PostgreSQL 16)]
  A -. optional events .-> K[Kafka]
  A --> G[Governance and Approval]
  G --> PG
  G --> E[Evidence hash chain]
  E --> PG
```

本地默认拓扑只需要 API、治理模块和 PostgreSQL。Kafka 是事件异步发布的可选依赖，外部模型和通知服务由 `local-demo` 确定性适配器替代。生产拓扑和完整模块边界见 [`docs/architecture/technical-baseline.md`](docs/architecture/technical-baseline.md)。

## 技术栈

- 后端基线为 Java 21、Spring Boot 3、PostgreSQL 16
- 前端基线为 React、TypeScript
- 事件总线为 Kafka 3.7，可选 Redis 和 MinIO
- API 使用版本化 REST 路径 `/api/v1`
- 认证生产方案为 OIDC/OAuth 2.1 JWT，本地可以使用受限的演示 JWT 或后端提供的本地认证配置

## 前置条件

- Docker Desktop 24 或更高版本，并启用 Compose v2
- PowerShell 7 推荐，Windows PowerShell 5.1 也可以运行 `scripts/demo.ps1`
- 如果要运行应用容器，需要保留 `backend/` 和 `frontend/` 目录及其构建文件

## 快速启动

在仓库根目录执行：

```powershell
Copy-Item .env.example .env
docker compose up -d postgres
docker compose ps
```

PostgreSQL readiness 通过后，应用代码可用 Compose 一次启动：

```powershell
docker compose --profile apps up -d
Invoke-RestMethod http://localhost:8080/api/v1/health/live
Start-Process http://localhost:5173
```

`apps` profile 使用源码挂载启动。若应用目录缺失，Compose 会因为挂载源码不存在而失败。也可以分别启动应用，让后端使用 `.env` 中的 PostgreSQL 连接参数，让前端把 API 基址设置为 `http://localhost:8080`：

```powershell
# backend 目录可用时，在 backend 目录按项目构建文件启动 Spring Boot
./gradlew bootRun --args='--spring.profiles.active=local-demo'

# frontend 目录可用时，在 frontend 目录执行
npm install
$env:VITE_API_BASE_URL = 'http://localhost:8080'
npm run dev -- --host 0.0.0.0
```

如果应用的实际启动命令或环境变量名称不同，保留 API 契约即可，将命令替换为应用目录自己的入口。本文不修改其他 Agent 的代码。

## 环境变量和端口

复制 `.env.example` 为 `.env` 后按需修改。默认端口如下：

| 变量 | 默认值 | 用途 |
| --- | --- | --- |
| `POSTGRES_DB` | `trusttrace` | 数据库名 |
| `POSTGRES_USER` | `trusttrace` | 数据库用户 |
| `POSTGRES_PASSWORD` | `trusttrace-local` | 本地数据库密码 |
| `POSTGRES_PORT` | `5432` | 宿主机 PostgreSQL 端口 |
| `BACKEND_PORT` | `8080` | API 宿主机端口 |
| `FRONTEND_PORT` | `5173` | Vite 宿主机端口 |
| `VITE_API_BASE_URL` | `http://localhost:8080` | 浏览器调用的 API 基址 |
| `SPRING_PROFILES_ACTIVE` | `local-demo` | 后端本地 profile |
| `TRUSTTRACE_DEMO_TENANT_ID` | `7f8e5b9a-7f25-4b9b-98f5-9e083d1c1a01` | 后端本地演示租户 |

演示脚本只读取 `TRUSTTRACE_API_URL`。它把 `X-Demo-Identity` 固定为 `demo-operator`，身份不能通过脚本参数覆盖。生产环境必须改用真实 IdP 签发的 JWT 和租户上下文。

## 演示路径

应用和 PostgreSQL 已启动后，运行：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
```

脚本会把实际策略动作与四个场景的预期动作逐一比较，任何不一致都会以非零状态退出。

脚本会执行健康检查，按固定 key 创建一个 Agent、三个工具和一个会话，再提交四个决策请求：

| 场景 | 工具 | 请求主体 | 预期动作 |
| --- | --- | --- | --- |
| 正常放行 | `ticket.lookup` | 固定演示身份 `demo-operator` 查询 `T-100` | `ALLOW` |
| 知识库越权阻断 | `knowledge.document.read` | 固定演示身份 `demo-operator` 读取 `finance-budget-2026` | `DENY` |
| 生产重启审批 | `production.restart` | 固定演示身份 `demo-operator` 携带 `CHG-100` | `REQUIRE_APPROVAL` |
| 费用自批阻断 | `expense.approve` | 固定演示身份 `demo-operator` 同时作为 applicant 和 approver | `DENY` |

输出中的 `approvalId` 可用于审批队列和审批详情演示：

```powershell
$headers = @{ 'X-Demo-Identity' = 'demo-operator' }
Invoke-RestMethod 'http://localhost:8080/api/v1/approvals?status=PENDING&page=0&size=20' -Headers $headers
Invoke-RestMethod 'http://localhost:8080/api/v1/approvals/<approval-id>' -Headers $headers
Invoke-RestMethod -Method Post 'http://localhost:8080/api/v1/approvals/<approval-id>/decision' `
  -Headers ($headers + @{ 'Content-Type' = 'application/json'; 'Idempotency-Key' = 'demo-approval-decision-v1' }) `
  -Body '{"decision":"APPROVED","reason":"Reviewed change CHG-100"}'
```

脚本用 `Idempotency-Key` 和稳定的 Agent、Tool、Session、Trace key 保证重复运行不会重复创建种子资源。重复运行会复用 API 返回的真实 Agent、Tool、Session、Trace、Span、Decision 和 Approval ID。脚本遇到 API 不可达、非 JSON 错误或请求失败时会输出 endpoint、status 和 body 并以非零状态退出。

## API 示例

健康检查不需要认证：

```powershell
Invoke-RestMethod http://localhost:8080/api/v1/health/live
Invoke-RestMethod http://localhost:8080/api/v1/health/ready
```

创建策略判定请求：

```powershell
$headers = @{
  'X-Demo-Identity' = 'demo-operator'
  'Content-Type' = 'application/json'
  'Idempotency-Key' = 'manual-decision-v1'
}
$body = @{
  traceId = '<trace-id>'
  spanId = '<span-id>'
  agentId = '<agent-id>'
  toolId = '<tool-id>'
  input = @{ service = 'billing'; environment = 'production'; changeTicket = 'CHG-100' }
  requestedBy = 'sre-operator'
} | ConvertTo-Json -Depth 10
Invoke-RestMethod -Method Post http://localhost:8080/api/v1/governance/decisions -Headers $headers -Body $body
```

查看时间线并验证证据：

```powershell
$timeline = Invoke-RestMethod 'http://localhost:8080/api/v1/traces/<trace-id>/timeline?page=0&size=100' -Headers $headers
$sequence = @($timeline.items | ForEach-Object { [int]$_.sequenceNo } | Sort-Object)
$verifyBody = @{ fromSequence = $sequence[0]; toSequence = $sequence[$sequence.Count - 1] } | ConvertTo-Json
Invoke-RestMethod -Method Post 'http://localhost:8080/api/v1/traces/<trace-id>/evidence/verify' -Headers $headers -Body $verifyBody
```

完整路径、请求字段和响应结构以 [`docs/architecture/api-contract.yaml`](docs/architecture/api-contract.yaml) 为准。

## 测试和检查

运行基础设施检查：

```powershell
docker compose config
docker compose ps
Invoke-RestMethod http://localhost:8080/api/v1/health/ready
```

运行后端和前端自带测试时，在各自目录执行项目定义的命令：

```powershell
Push-Location backend
mvn -B -q test
Pop-Location

Push-Location frontend
npm test
npm run build
Pop-Location
```

交付脚本本身可以先做 PowerShell 语法解析，不会访问 API：

```powershell
$tokens = $null
$errors = $null
[System.Management.Automation.Language.Parser]::ParseFile(
  (Resolve-Path ./scripts/demo.ps1), [ref]$tokens, [ref]$errors
)
if ($errors.Count) { $errors | Format-List; exit 1 }
```

## 数据重置和故障恢复

保留数据库卷，仅停止本地服务：

```powershell
pwsh ./scripts/reset.ps1 -KeepPostgresVolume
```

删除容器和 PostgreSQL 数据卷，重新开始演示：

```powershell
pwsh ./scripts/reset.ps1 -Confirm
docker compose up -d postgres
```

常见问题处理：

| 现象 | 处理 |
| --- | --- |
| `postgres` 没有 ready | `docker compose logs postgres`，确认 `POSTGRES_PORT` 未被占用后重启 `docker compose up -d postgres` |
| API 连接失败 | 确认后端在 `8080`，或设置 `$env:TRUSTTRACE_API_URL` 后重跑脚本 |
| 浏览器请求 CORS 失败 | 确认后端允许 `http://localhost:5173`，并检查 `VITE_API_BASE_URL` 与实际 API 端口一致 |
| 401 或 403 | 确认后端的本地演示身份适配仍接受固定的 `X-Demo-Identity: demo-operator`，生产环境则使用真实认证上下文 |
| 脚本重复运行出现 409 | 检查 `Idempotency-Key` 是否被网关丢弃。固定资源 key 的重复请求应返回原结果或可识别的幂等冲突 |
| `apps` profile 找不到源码目录 | 确认 `backend/` 和 `frontend/` 存在，或按上面的本地命令分别启动 |
| Kafka 不可用 | 当前后端演示实现不依赖 Kafka，直接使用 PostgreSQL 的本地确定性规则 |

## 兼容说明

架构文档描述了 Kafka、Keycloak、MinIO 和独立治理模块的生产拓扑，本地 Compose 默认只提供 PostgreSQL。当前后端使用 `DB_URL`、`DB_USER`、`DB_PASSWORD` 和 `X-Demo-Identity`，前端使用 `VITE_API_BASE_URL` 并发送 `X-Tenant-Id`。前端 API 客户端还请求了契约未定义的 `/api/v1/events`，因此事件列表页面与后端当前实现存在兼容差异，其他 Agent 可以按产品契约补齐。README 和演示脚本只使用已实现的 REST 路径，不直接访问数据库或内部 repository。
