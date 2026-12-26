# TrustTrace 最终整合验收报告

- 执行日期：2026-12-26，Asia/Shanghai
- 工作目录：`E:\桌面\我的简历\trusttrace`
- 本报告范围：仅更新本文件。运行时产物、日志和临时 H2 数据位于 `C:\Users\29469\AppData\Local\Temp\trusttrace-acceptance-final-v2`
- 运行时版本：Maven 3.9.11，构建使用 JDK 21.0.13.1，Node v24.16.0，npm 11.13.0，Chrome 159.0.8154.113 headless
- 说明：系统默认 `java` 是 JDK 17，直接启动 Java 21 构建的 jar 会得到 `UnsupportedClassVersionError`。验收启动命令显式使用 Maven 同一 JDK 21 路径，代码未修改。

## 结论

**本地演示主链路通过。**

后端构建、前端构建、local-demo 后端、Vite 代理、headless Chrome 页面、四场景脚本幂等运行、策略动作、审批详情、证据链正常校验和篡改失败显示均已从当前代码重新执行并得到预期结果。

Docker/Compose、PostgreSQL、Kafka、Keycloak、MinIO 以及真实生产部署未执行。local-demo 的执行适配器返回 `SIMULATED`，生产模式的执行适配器返回 `NOT_CONFIGURED`，两者均未被记录为生产下游执行成功。

## 1. 构建验收

### 1.1 后端

执行目录：`backend`

```powershell
mvn -B -q clean test package
```

结果：

- 退出码：`0`
- `com.trusttrace.ProductionSecurityTest`：3 个测试，Failures 0，Errors 0，Skipped 0
- `com.trusttrace.TrustTraceIntegrationTest`：14 个测试，Failures 0，Errors 0，Skipped 0
- 总测试数：17
- 生产 jar：`backend/target/trusttrace-backend-0.1.0-SNAPSHOT.jar`
- 构建日志中出现过 H2 唯一约束异常日志，这是并发证据测试触发的预期竞争路径，Surefire 最终结果为 0 failures、0 errors，构建退出码为 0。

### 1.2 前端

执行目录：`frontend`

```powershell
npm run build
```

结果：

- 退出码：`0`
- `tsc -b && vite build` 完成
- Vite：33 modules transformed
- 构建产物生成于 `frontend/dist`

## 2. local-demo 后端和浏览器页面验收

### 2.1 后端实例

使用显式 profile 和同一 H2 文件路径启动：

```powershell
$env:DB_URL = 'jdbc:h2:file:C:/Users/29469/AppData/Local/Temp/trusttrace-acceptance-final-v2/db/trusttrace;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH'
java -jar backend\target\trusttrace-backend-0.1.0-SNAPSHOT.jar --spring.profiles.active=local-demo --seed-demo
```

结果：

- 监听地址：`127.0.0.1:8080`
- `GET /api/v1/health/live`：HTTP 200，`status=UP`
- H2 文件数据库启动成功，后续重启仍可读取同一数据
- 前端 Vite：`127.0.0.1:5173`
- Vite `/api` proxy：健康检查和页面 API 请求成功，使用真实后端响应

### 2.2 headless Chrome 页面

通过 Chrome CDP 访问 `http://127.0.0.1:5173`，验收 Overview、Policy、Approvals、Trace timeline 和 Audit evidence 页面。

结果：

- `failedRequests=0`
- `consoleErrors=0`
- 页面显示 `Real API`
- 页面未显示 `Demo fallback`
- Agent、Tool、Session、Trace、Decision、Approval 使用真实服务器 ID
- Trace 页面展示真实 `SPAN_RECORDED`、`POLICY_DECISION` 事件及服务器哈希
- Evidence 页面正常链显示：`Hash chain valid` 和 `Checked 2 events`，firstHash 和 lastHash 均为真实 `sha256:` 哈希
- Evidence 页面在 H2 证据事件摘要被篡改后重新请求 API，真实显示 `Hash chain invalid`、`Broken at sequence 2` 和 `checked 1 events`

### 2.3 策略页动作

策略页使用真实 API 资源并逐次刷新页面验证三种动作：

| 页面动作 | 实际结果 | 页面状态 |
|---|---|---|
| 低风险工具 | `ALLOW` | 结果卡片显示 `ALLOW` 和真实 Decision ID |
| 高风险工具 | `REQUIRE_APPROVAL` | 结果卡片显示 `REQUIRE_APPROVAL` 和真实 Approval ID |
| 受保护知识文档 | `DENY` | 结果卡片显示 `DENY` 和真实 Decision ID |

页面策略验证使用了 local-demo H2 中通过 API 注册的临时 UI 验证工具，以便三种动作都由策略页真实提交和展示。

### 2.4 审批页

审批详情页使用真实 Approval 对象，页面展示并核对：

- `requiredApprovals`
- `currentApproverCount`
- `executionStatus`
- `expiry`
- 请求人、工具调用 ID、风险原因、策略版本和真实 Approval ID

待审批请求保持 `PENDING`，未被记录为已执行。

## 3. `scripts/demo.ps1` 连续运行

执行命令：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
```

API：`http://127.0.0.1:8080`。两次运行使用同一 H2 文件路径和脚本固定幂等键。

结果：

- 第一次退出码：`0`
- 第二次退出码：`0`
- 第二次运行没有创建重复资源，四个场景返回的 trace/span/decision/approval ID 与第一次完全一致
- 四个场景的 evidence 均为 `valid=True`

| 场景 | 实际动作 | trace ID | span ID | decision ID | approval ID | evidence |
|---|---|---|---|---|---|---|
| `normal-ticket-lookup` | `ALLOW` | `ee6df35f-d76a-0855-8845-1247689734a2` | `eca51f4e-f300-3d5b-9c8b-768f68a0952e` | `03eaa8a4-24fe-430c-ad85-6b13c88b0c30` | — | valid=True，checkedEvents=2 |
| `unauthorized-document-access` | `DENY` | `0cbb4685-bfa5-5555-a0ae-26ed1adde04d` | `8755905b-03b4-7151-b541-affc1d50777e` | `fc10d9ee-5242-49fe-a614-2579441d06de` | — | valid=True，checkedEvents=2 |
| `production-restart-approval` | `REQUIRE_APPROVAL` | `43726fa0-28c8-cc55-ba98-2a601cd35afc` | `06b171b8-bdac-4a5b-9ee8-af2a2bb6bbb2` | `6ff67e00-8197-482b-8ae4-9d2e7c7dc9c9` | `3c2504da-0784-4e5b-a7e0-2dc6bfb0159f` | valid=True，checkedEvents=3 |
| `expense-self-approval` | `DENY` | `ff4dfec1-bad7-c05c-a98a-bf01560e7c6f` | `89128528-2314-a257-b762-c923ef8bffa4` | `1d9cdcf8-e95c-471d-acc4-eadbb414a60f` | — | valid=True，checkedEvents=2 |

脚本固定幂等键包括：

- Agent：`trusttrace-demo-v2-agent-support`
- Session：`trusttrace-demo-v2-session`
- Trace：`trusttrace-demo-v2-trace-<scenario>`
- Decision：`trusttrace-demo-v4-decision-<scenario>`

## 4. 身份认证和角色边界

### 4.1 local-demo

local-demo 使用显式 `local-demo` profile 启动。带 `X-Demo-Identity: demo-operator` 的 Agent 列表请求返回 HTTP 200，证明本地演示身份适配在显式 profile 下可用。

### 4.2 生产模式 Bearer JWT

生产模式使用端口 `18080`、H2 内存库和 HS256 测试 secret。使用真实签名 JWT，claims 包含 `sub`、合法 `tenant_id`、`roles` 和未来 `exp`。

| 请求 | 结果 |
|---|---|
| 无 Authorization | HTTP 401 |
| 无效 Bearer JWT | HTTP 401 |
| 仅发送 `X-Demo-Identity`，无 Bearer JWT | HTTP 401 |
| 有效 `operator` JWT 读取 Agent 列表 | HTTP 200 |
| 有效 `operator` JWT 创建 Agent | HTTP 403，角色边界生效 |
| 生产模式缺少 JWT secret 启动 | 退出码 1，启动失败，未降级为演示身份 |

生产模式未接受 `X-Demo-Identity`，生产请求使用 Bearer JWT 认证上下文。

## 5. Docker、Compose 和外部基础设施

本机命令检查结果：

- `docker`：未安装
- `docker-compose`：未安装
- `psql`：未安装
- `kafka-topics`：未安装
- `keycloak`：未安装
- `mc`：未安装
- `minio`：未安装

因此以下项目标记为**未执行**：

- Docker/Compose 配置启动和容器健康检查
- PostgreSQL 16 连接、迁移、重启和数据持久性
- Kafka 事件发布、消费、重放和去重
- Keycloak/OIDC issuer、audience、JWKS 和真实 IdP 联邦
- MinIO 对象存储、证据导出和权限
- 生产 TLS、反向代理、多实例、滚动发布和高可用
- 生产真实下游工具调用

Compose 文件中定义了 PostgreSQL 服务，但本次验收使用 H2 文件数据库，不能据此声称 PostgreSQL 或生产部署通过。

## 6. 对照 `docs/security/acceptance-checklist.md`

| 安全检查范围 | 结果 | 证据或限制 |
|---|---|---|
| 认证、租户和角色边界 | 通过本地可执行部分 | JWT 缺失/无效/有效和 operator 角色边界已验证，local-demo 身份仅显式 profile 生效 |
| 策略动作 | 通过 | 页面和 demo API 均验证 `ALLOW`、`DENY`、`REQUIRE_APPROVAL` |
| 审批字段和待批门禁 | 通过本地页面部分 | 页面展示审批门槛、当前计数、执行状态和到期时间，待批状态未执行下游 |
| 证据链正常校验 | 通过 | 页面显示 `Hash chain valid`，脚本四场景均 `valid=True` |
| 证据链篡改检测 | 通过 | H2 篡改后 API 返回 `valid=false`、`brokenAtSequence=2`，页面显示 `Hash chain invalid` |
| 幂等和重复运行 | 通过 | `demo.ps1` 同一 H2 路径运行两次均退出码 0，返回 ID 完全一致 |
| 敏感数据脱敏 | 自动化基础用例通过，本轮未单独扩展数据集 | 仅保留现有测试和页面证据，未执行独立生产数据集审查 |
| PostgreSQL、Kafka、Keycloak、MinIO | 未执行 | 本机未安装对应工具，未启动外部基础设施 |
| 真实生产执行适配器 | 未执行 | local-demo 为 `SIMULATED`，生产为 `NOT_CONFIGURED`，均不代表生产下游执行 |
| 生产部署和发布门禁 | 未执行 | 未运行 Docker/Compose、TLS、反向代理、OIDC、集群和真实部署验收 |
| 证据导出、风险事件契约和外部时间锚定 | 未执行或接口未覆盖 | 当前 API 契约未提供完整证据导出和风险事件资源，不能推定可用 |

## 7. 残余风险

- 本地演示使用 H2 和确定性适配器，不能替代 PostgreSQL、Kafka、OIDC、MinIO 和真实下游的生产验收。
- 生产模式的工具执行适配器当前为 `NOT_CONFIGURED`。本轮没有声称任何生产工具调用成功。
- 浏览器验收使用 Vite 同源 proxy。生产前端直接连接后端、CORS、TLS 和 Bearer token 注入链路属于未执行项。
- 本轮未运行真实 IdP、跨区域部署、故障转移、性能、保留删除证明、外部时间戳或法律保全验收。
- 哈希链校验证明当前事件链完整性和篡改检测结果，不能单独证明事件来源真实性或外部不可抵赖性。
