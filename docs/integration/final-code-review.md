# TrustTrace 最终代码与安全审查

审查人：Codex · 2026-12-26。本机工作区为普通目录，未取得 Git commit。审查覆盖产品、架构、OpenAPI、安全基线、前后端源码、配置及演示脚本。构建和运行复测使用临时副本、回环地址和内存 H2，样本均为合成数据。

**发布门禁：失败。真实 API 网页演示：失败。三个业务场景的 MVP 验收：失败。** 当前可以在受控本机展示单独的 API 决策、单人审批和正常链查询，或明确标为样例的界面。开放 P0 涉及身份、持久层写入、执行审批门禁和证据完整性。默认网页还存在跨域失败、审批事实失真和证据误报。通过构建与正常链检验，只确认下文列出的具体能力。

基线：[产品规格](../product/market-and-product-spec.md)、[技术基线](../architecture/technical-baseline.md)、[OpenAPI](../architecture/api-contract.yaml)、[安全审查](../security/security-review.md)、[全栈验收](../security/acceptance-checklist.md)。

## 运行证据

| 项目 | 结果 | 复测入口及证据 |
|---|---|---|
| Java 21 构建和现有测试 | 通过 | 在 `backend` 运行 `mvn -B -q test package`，退出 0。Surefire 共 6 项、0 失败、0 错误、0 跳过。测试含租户查询单例、注册、策略、同一主体拒绝自批、绑定不符、过期决定和单事件正常链。见 [TrustTraceIntegrationTest](../../backend/src/test/java/com/trusttrace/TrustTraceIntegrationTest.java)。 |
| 前端生产构建 | 通过 | 在 `frontend` 运行 `npm.cmd run build`，退出 0。TypeScript 和 Vite 5.4.21 均通过。 |
| 本地 HTTP 正常路径 | 通过 | Java 包以 `--seed-demo --server.address=127.0.0.1 --server.port=18080 --spring.datasource.url=jdbc:h2:mem:review` 启动，readiness 为 200、database UP。使用真实种子 UUID 走通 session 201、trace 202、低风险票据 200 ALLOW、生产重启 202 REQUIRE_APPROVAL、审批从 PENDING 到 APPROVED。时间线有 5 条事件，固定样本 `attributes.prompt` 显示为 `[REDACTED]`。校验返回 `valid=true, checkedEvents=5`。Trace `408f5f19-dc86-4516-a33f-aed44897c9c1`，Approval `1e688bd4-4863-4b2f-b6d8-7a028e38bbd6`，校验 Request ID `2229fab2-d2dd-4288-a5e2-622d69fa80c6`。这些 ID 属于临时实例。 |
| 浏览器接入 | 失败 | 使用配置真实基址 `http://127.0.0.1:18080` 的生产构建，从 `http://127.0.0.1:15173` 打开 Chrome。预检返回 403，控制台报告缺少允许源头。总览同时显示 `Failed to fetch` 和“策略引擎在线”。策略页产生带样例提示的决策。证据页在同样的网络失败下显示 `VALID` 和“5 个事件”，该页没有样例提示。 |
| 根目录演示脚本 | 失败 | 运行 `powershell.exe -NoProfile -File ./scripts/demo.ps1 -ApiBaseUrl http://127.0.0.1:18080`，liveness 通过，首次查询即因无效 URI 退出 1。 |
| 部署与负向覆盖 | 未验证 | 当前运行证据限于 H2 和本机 Chrome。PostgreSQL/Compose、真实 IdP、并发负向、证据异常夹具、依赖扫描、故障注入、移动端和性能指标仍需复测。源码确定的缺项在下文标为失败。 |

## P0 · 发布阻断

### P0-01 用户可选择 demo 主体，服务端缺少可信认证与角色授权

- **发现**：`DemoIdentity` 由可选请求头选择两个租户，缺失或空白映射到主租户。API 没有 JWT 验证、scope、资源级角色检查或限制 demo adapter 的 profile。Compose 发布后端端口，应用配置也未限定监听回环地址。`requestedBy` 会覆盖请求体值，这是正确方向，但来自同一个客户端选择的标头。租户限定的读查询与服务端覆盖写入 `tenantId` 提供基本隔离，仍依赖主体映射的真实性。生产 RLS 和迁移未实现。
- **核对与复测**：本机隔离后端的无凭据 `GET /api/v1/agents` 实际返回 200 及主租户种子。发布回归应令缺失或无效凭据返回 401，禁止未授权主体访问审批、登记及证据接口，并覆盖各实体的异租户列表、详情和写入。检查生产部署启动时 demo adapter 未注册，纯本地 demo 明确绑定回环。
- **定位与修复**：平台/后端接入可信 OIDC、权限映射、对象级授权和数据库 RLS，并把 demo 设为显式启用的本地配置。[DemoIdentity.java](../../backend/src/main/java/com/trusttrace/api/DemoIdentity.java#L8)、[ApiController.java](../../backend/src/main/java/com/trusttrace/api/ApiController.java#L17)、[application.properties](../../backend/src/main/resources/application.properties)、[Compose](../../docker-compose.yml#L20)、[OpenAPI bearerAuth](../architecture/api-contract.yaml#L11)。

### P0-02 Trace/Span 写入存在跨租户及跨类型主键碰撞风险

- **发现**：Trace/Span 采用客户端 UUID 作为共享 `domain_records` 的单列主键，UUID 查重只查当前租户 Trace，Span 仅在当批内检查。实体使用原始类型 `long` 作为 `@Version`。仓库 `save` 对非空手工主键走 JPA merge，查找的主键不含 tenant/kind。静态分析显示已有同主键且版本相符的记录存在被合并覆盖的风险，受影响对象包含其他类型记录和异租户审计事实。读取测试只覆盖显式带租户的 repository 查询。
- **核对与复测**：已核对项目 Spring Data JPA 3.4.5 中 `isNew` 和 `save` 的实际分支。持久层回归应固定覆盖跨租户、跨类型和跨 Trace 的标识冲突，断言原记录、归属和证据数量都保持正确。运行层复测待做。
- **定位与修复**：后端使用服务端内部主键和租户限定的领域唯一键，新增走 insert 并依赖数据库约束，变更只能通过已授权对象且禁止变更租户/类型。对已有数据制定迁移和完整性检查。[TrustTraceService.java](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L70)、[StoredRecord.java](../../backend/src/main/java/com/trusttrace/domain/StoredRecord.java#L9)、[RecordRepository.java](../../backend/src/main/java/com/trusttrace/domain/RecordRepository.java)、[Spring Data JPA 实体状态判定](https://docs.spring.io/spring-data/jpa/reference/jpa/entity-persistence.html)。

### P0-03 缺少执行门禁，单人终态无法满足双人审批

- **发现**：决策只持久化返回值。树中没有执行服务、受控工具代理、模拟下游执行计数或经决定授权的结果采集。首名不同主体一提交就把审批变成 APPROVED，第二名再提交落入终态冲突。绑定只覆盖 Agent/Tool ID、input 和请求主体，决定时比较两份已存快照，客户端绑定可省略。没有执行时重校目标、参数、身份、策略/工具版本、时效或原子地消费批准。策略异常走 500，缺少独立执行边界验证故障关闭。当前没有实际下游调用，待批和拒绝的零调用行为无法由此证明。
- **核对与复测**：本机生产重启样本经一次 reviewer 决定即 APPROVED。以该样本做发布回归，首个批准后模拟下游计数为零且仍待第二人，两名独立且有权限的主体及有效窗口才可触发一次。拒绝、过期、参数变化和策略不可用的样本须显示明确拒绝并保持计数为零。
- **定位与修复**：治理/后端实现角色化多阶段审批和执行前可信授权，绑定完整请求快照并记录独立的工具结果及 decisionId。[审批与绑定](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L105)、[审批 HTTP 入口](../../backend/src/main/java/com/trusttrace/api/ApiController.java#L29)、[生产变更验收 I-3–I-8](../security/acceptance-checklist.md)。

### P0-04 证据校验没有覆盖实际证据内容与完整序列

- **发现**：追加时摘要内容参与 payloadHash，读取校验时只使用存储的 payloadHash，未重算实际 `summary`。首条的 previousHash 取自同一条记录，序号连续性、范围完整性及空结果也未检查。无可信清单来确认首尾和总数。追加以记录数量加一生成序号，依赖创建时间找尾项，缺少单 Trace 并发串行或序号唯一约束。两次并发追加存在重复序号和链分叉风险。实现使用管道分隔编码和裸十六进制，分别与架构长度前缀以及 OpenAPI 的 `sha256:` 格式不符。
- **核对与复测**：正常单事件测试和本机五事件正常链通过。验收补充内容完整性、首尾、缺序、空范围、分段边界和并发追加的固定数据校验。对不完整或不一致快照应返回失败并定位断点。以已知五事件 Trace 请求不覆盖任何事件的范围可核对空结果语义，当前逻辑会把该范围报告为有效、零事件。
- **定位与修复**：证据/后端在同一事务内分配并约束序号，校验以真实规范事件和确定的边界为依据，暴露有意义的缺口状态，统一摘要格式并保留历史格式兼容性。[verify 与 appendEvidence](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L141)、[架构事件协议](../architecture/technical-baseline.md)、[时间线及校验 schema](../architecture/api-contract.yaml#L515)。

## P1 · 真实网页演示或关键验收阻断

### P1-01 默认跨域失败，策略工作台的请求也无法命中真实资源

- **复现**：分别启动前后端，打开总览并查看浏览器 Network。前端每次发送 `X-Tenant-Id`，API 无对应 CORS 配置，Vite 无同源代理。已实测预检 403 `Invalid CORS request`。打开策略页提交任一场景，页面会回退到预设结论。即便接通网络，实际请求仍用带前缀随机 ID 和占位 Agent ID，后端需要已创建的 UUID，不能生成真实决定。
- **修复门槛**：集成/前端配置明确的同源代理或允许源，并使用真实会话、Trace、Span、Agent 和 Tool。显示真正的 `X-Request-Id` 或 Problem `requestId`，省略拿 Decision ID 截取的替代值。总览读取 readiness，所有样例和未接入功能在各自区域标识。远程网页也需配置正确站点 API 基址，避免访问观众自己的 localhost。[API client](../../frontend/src/api.ts#L7)、[策略页](../../frontend/src/App.tsx#L49)、[Vite 配置](../../frontend/vite.config.ts)、[Compose](../../docker-compose.yml#L38)。

### P1-02 证据 UI 把失败当成功，真实时间线类型与数据形状不兼容

- **复现**：使用默认 Trace 打开审计证据，触发校验。实测在 CORS 失败时出现绿色 `VALID`、固定 5 个事件，且无样例提示。源码显示 Trace 页在请求失败时填入 `valid:true`，两页都不会据服务端 `valid:false` 显示失败。切换 Trace 也可能保留旧结果。时间线只识别样例类型，后端 `SPAN_RECORDED`、`POLICY_DECISION`、`APPROVAL_*` 会落入“执行结果”。真实摘要包含 `attributes` 等对象，直接作为 React child 渲染会报错，交叉核对可用本机正常路径的首个事件。单个事件也被无条件标“已关联”。
- **修复门槛**：前端将未验证、加载、失败、链失效和通过作为不同状态，绑定当前 Trace，呈现真实事件数、首尾哈希、断点及 Request ID。用类型安全的脱敏摘要组件显示真实事件并正确关联决定、审批和结果。失败、切换记录、慢请求及空响应均有回归。[Trace 与 Evidence](../../frontend/src/App.tsx#L55)、[校验客户端](../../frontend/src/api.ts#L29)。

### P1-03 审批页面与后端状态、权限上下文和真实参数脱节

- **复现**：在本地种子 Trace 产生待审并通过 API 读取真实详情，与网页“审批详情”对照。页面固定显示双人原因、生产命令、特定版本和“待审批”，即使数据为 APPROVED；客户端类型也缺少 `target`、`riskReason`、操作者与决定原因等字段。批准/拒绝发送固定理由、吞掉错误且不刷新。两个终态 Tab 只过滤既有 PENDING 请求，计数恒 0。错误或不存在的详情 ID 可能显示另一个样例对象，操作按钮仍绑定输入 ID；没有当前登录角色、职责分离提示或可用动作。
- **修复门槛**：前端呈现 API 授权后的同一对象、服务端状态与参数摘要，按真实状态和可用权限启用动作。审批表单要求实际理由，保留重试 key，成功后刷新，失败显示原因和 Request ID。详情验收需覆盖待批、拒绝、过期、终态和无权限，样例页面固定只读。[审批客户端](../../frontend/src/api.ts#L23)、[审批队列与详情](../../frontend/src/App.tsx#L52)、[审批持久字段](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L117)。

### P1-04 数据最小化仅覆盖部分 Span 摘要

- **发现**：Trace 与 Span 均保存原始 JSON，Agent/Tool/Session 可持久化并回显透传字段。审批 `target` 存储并随列表和详情返回整个 `input`，审批原因直接进证据。Span 证据递归按字段名处理有限词表，缺少字段白名单和受控原文读取；普通字段名中的敏感值仍会留下。页面的掩码与“已脱敏”来自固定文案，无法约束网络响应。本次只观察到一个 `prompt` 字段在 Span 摘要被替换。
- **核对与修复门槛**：使用合成标记做字段级验收，检查默认列表、详情、时间线、存储、日志和错误响应。涉及原文时要求独立授权和读取留痕。后端实施输入/响应 DTO 及白名单并先最小化再持久化，前端仅显示真实脱敏状态。真实凭据和个人数据进入环境前关闭该缺口。[存储及审批快照](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L83)、[脱敏规则](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L165)、[固定掩码](../../frontend/src/App.tsx#L53)。

### P1-05 审批状态机及幂等未达到并发、过期和重试门槛

- **发现**：顺序写满足部分契约。现有测试确认同主体拒绝、绑定显式不符拒绝、终态冲突和晚到请求转 EXPIRED。事务及 `@Version` 保护单行更新，但未把乐观锁竞争映射为 409。过期只在提交决定时刷新，列表/详情仍可能为 PENDING；此分支没有证据事件及幂等结果，第一次可返回 200 EXPIRED，重试转为 409。没有撤销/转派。理由未校验类型及长度，缺少理由时 `Map.of` 会触发异常，空理由缺少显式拦截。
- **复现与修复门槛**：同一有效 Trace 请求用相同 key/body 重试实测 202 `DUPLICATE`，这是 OpenAPI Trace 枚举允许的信息，通用“原结果”承诺需要注明例外。其它写入目前只存资源 ID，不存原 HTTP 状态/响应快照，冲突码统一为 `STATE_CONFLICT`。同 key 并发的先查后写依赖唯一约束兜底，输家可能落 500；不同 key 的业务逻辑键无数据库唯一约束。使用固定超时夹具、两份并发决定和丢响应重试验收一次合法迁移、稳定回放、冲突语义和一条审计事件。过期删除后同键重登记的事务顺序需要实测，跨用户幂等命中前也应先授权。[approve/幂等](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L126)、[幂等唯一约束](../../backend/src/main/java/com/trusttrace/domain/IdempotencyRecord.java#L7)、[统一错误](../../backend/src/main/java/com/trusttrace/api/ApiErrorHandler.java#L28)、[合同](../architecture/api-contract.yaml#L296)。

### P1-06 合同校验、执行关联和错误映射不完整

- **发现**：控制器使用松散 Map，Agent/Tool 仅验证 key 非空，状态、风险等级及 contentHash 也可透传。入库验证包含批量大小、同批 Span ID/序号唯一，但不校验 root/parent、Span 状态、时间先后或上传序号顺序。决策只要求同租户 Agent/Tool/Trace 存在，未校验 Span 属于该 Trace、Trace 属于该 Agent、Agent 启用、工具已绑定或参数符合工具 schema。策略先给出 ALLOW，只由固定规则及精确匹配的 HIGH/CRITICAL 提升动作，未知配置缺少拒绝分支。运行结果不能由受信执行记录关联回 decisionId。时间线缺少完整 actor、Agent 版本和关联 ID，也无数据质量提示。实际生产样本中 APPROVAL_REQUESTED 排在 POLICY_DECISION 之前，调查者无法仅凭序列还原因果。
- **复现与修复门槛**：在本地用默认网页 Trace `trace-ops-001` 直接调用校验接口实测 500 INTERNAL_ERROR；这是 UUID 路径绑定错误，应返回一致、可定位的客户端错误。合同负向套件补齐缺头、坏 JSON、缺必填、错误枚举、页码/大小越界、坏父子引用与非法范围。readiness 503 使用硬编码 body requestId `health`；普通错误不暴露栈，但不应再把路由、绑定与乐观锁错误统归 500。后端引入 DTO/输入约束、资源关联校验及专门错误映射，分页在数据库执行，OpenAPI 补齐实际 401/403/404/422 并锁定错误码。[控制器](../../backend/src/main/java/com/trusttrace/api/ApiController.java#L18)、[写入与决策](../../backend/src/main/java/com/trusttrace/domain/TrustTraceService.java#L70)、[错误处理](../../backend/src/main/java/com/trusttrace/api/ApiErrorHandler.java)、[请求 ID](../../backend/src/main/java/com/trusttrace/api/RequestIdFilter.java)。

### P1-07 脚本、告警、导出与产品控制面尚不能串联

- **复现**：按根 README 启动后执行根 `scripts/demo.ps1`。已实测 `"$CollectionPath?page=0&size=100"` 插值令 URL 变为 `…=0&size=100`，四项场景一个都未执行。静态复核还发现环境从自动变量 `$Input` 读取，重跑时随机 Trace/Span 与固定写入幂等键不匹配，且请求体角色会被标头身份覆盖。脚本末尾仅打印带占位 ID 的校验命令。
- **告警与导出**：前端请求 `/api/v1/events`，当前没有该资源，直接 HTTP 实测 500；总览在其他接口恢复后仍可将样例风险事件混到真实视图。风险页无流转、关联跳转和导出动作，证据页无真实 manifest 或 JSONL 下载。产品有要求，OpenAPI 对告警和导出遗漏了接口，`REDACT` 也缺少契约表达。Agent 登记、发布按钮及部分筛选未接入，策略发布/优先级/版本历史和告警处置都未实现。
- **修复门槛**：集成修复脚本并在同一实例连续运行两次，以真实关联 ID 验证决策、审批、结果和证据。产品/后端补齐告警、导出、策略和版本能力及授权合同，前端按服务端事实呈现。对受控预览可明确标识缺项，完成当前产品规格仍需交付并复测。[根脚本](../../scripts/demo.ps1#L47)、[决策 fixtures](../../scripts/demo.ps1#L139)、[总览与风险页](../../frontend/src/App.tsx#L36)、[告警/导出客户端](../../frontend/src/api.ts#L30)、[产品 MVP](../product/market-and-product-spec.md)。

## P2 / P3 · 整合质量与残余风险

| 级别 | 发现 | 收口条件 |
|---|---|---|
| P2 | 事务涵盖本地业务及证据入库，架构要求的 outbox/Kafka relay、去重、失败告警、恢复和保留期未实现。本次也未验证 PostgreSQL、限流、请求体大小、安全头、TLS、日志、依赖和恢复。 | 平台/运维确认部署验收范围。在发布工件上分别留存 PostgreSQL/RLS、故障恢复、依赖扫描和配置证据。面向生产的架构承诺需在交付前验收。 |
| P2 | 根 README 仍含缺失的 `gradlew`、`npm test`，Compose 默认 app 命令无 `--seed-demo`，后端脚本固定 8080 且提示不存在的 `mvnw`。实际种子只有一个支持 Agent、两个工具及会话，没有三场景或预置完整 Trace。 | 集成同步且复测文档命令、端口、种子以及重置后的两次演示。核对 [README](../../README.md)、[后端脚本](../../backend/demo.ps1)、[DemoSeeder](../../backend/src/main/java/com/trusttrace/DemoSeeder.java)。 |
| P2 | 正常链内部一致性与来源可信是两项要求。当前没有独立离线验校、可信快照、来源签名和外部锚定，生产保留/驻留亦待确认。 | 证据负责人记录信任边界与可接受期限。签名、WORM/锚定及跨区域恢复按部署范围单独验收。 |
| P3 | 图标集中渲染为同形方框，主表详情依赖鼠标点击。CSS 有响应式断点和字体 fallback，本次未做移动端、键盘与截图验收。 | 前端在桌面/窄屏和键盘中验证导航、长摘要及错误文案。见 [icons](../../frontend/src/icons.tsx)、[styles](../../frontend/src/styles.css)。 |

## 三个业务场景

| 场景 | 已有真实能力 | 未达到的价值证明及复测条件 |
|---|---|---|
| 企业知识库 K-1–K-7 | 自动化确认 `knowledge.search` 对指定财务标识 DENY；本机低风险票据查询得到 ALLOW。两者表明规则可以产生真实判定。 | 风险规则依据关键词和客户端 context，无员工/授权主体文档 ACL、检索适配器、回答和 `document_id/page` 引用。需在同一固定文档上展示授权检索与未授权阻断，加入不可信文档处理证据，核对调用计数和一条可验证的完整 Trace。 |
| IT 变更 I-1–I-8 | 本机生产重启判定 202、真实审批记录和人工批准写入时间线。 | 高风险工具兜底统一转审，缺少受控测试环境重启、窗口、命令 allowlist、双人门禁和真实模拟结果。后端环境判断对 `context.environment=PRODUCTION` 与 `input.environment=prod` 采用不同路径。修复后在同一个流程用测试环境 ALLOW、生产待两人、变更/拒绝/过期、一次模拟执行和证据定位证明控制效果。 |
| 费用审批 F-1–F-8 | 政策代码有申请主体相同的拒绝分支和高风险通用审批。网页费用回显来自固定样例。 | 策略没有金额、成本中心、预算或供应商规则。脚本期望 `finance-user` 自批 DENY，但 API 会替换为 `demo-operator`，按当前规则走通用审批是静态推断。需要同一版脱敏单据验证低额建议、阈值转审、职责分离、拒绝后零记账和授权后的单次模拟记账，界面展示对应单据/预算、理由和证据关联。 |

规则定位：[LocalDeterministicPolicyEngine](../../backend/src/main/java/com/trusttrace/domain/LocalDeterministicPolicyEngine.java)、[集成测试](../../backend/src/test/java/com/trusttrace/TrustTraceIntegrationTest.java)、[产品三个场景](../product/market-and-product-spec.md)、[场景验收](../security/acceptance-checklist.md)。

## 产品验收状态

| 验收组 | 已验证的局部结果 | 总体状态 |
|---|---|---|
| G-01 健康与错误 | liveness/readiness 在 H2 中正常。 | **失败**。浏览器在线标识为常量，网络失败依然显示在线。 |
| G-02/G-03/G-07 身份、隔离、权限和脱敏 | 服务层读取隔离单例通过，Span 样例字段脱敏可见。 | **失败**。可信身份、角色、持久层租户边界和默认敏感数据最小化未满足。 |
| G-04/G-05 幂等与采集 | 顺序 Trace 重试返回同一 Trace，当前批内验证 ID/序号不重复。 | **失败**。关联、错误映射、过期和确定的并发语义不足。 |
| G-06 证据校验 | 五事件正常链返回通过及首尾摘要。 | **失败**。内容、边界及前端失败状态未达标。 |
| G-08 决策与故障 | 实际 API 支持 ALLOW/REQUIRE_APPROVAL，现有自动测试覆盖指定知识库 DENY。 | **失败**。工具及参数授权和执行门禁缺项，故障关闭未验证。 |
| AC-01/02 登记、版本和策略 | 支持基础登记、租户查询、固定规则和版本标签。 | **失败**。完整字段、风险发布检查、不可变版本绑定、冲突规则及策略发布未交付。 |
| AC-03/04 执行和审批 | 决策及单人审批可持久化，直接自批检查和部分终态可重现。 | **失败**。执行门禁、双人、绑定、时效、理由与权限未达门槛。 |
| AC-05/06 审计和告警 | 能读取部分真实事件和做正常链校验。 | **失败**。完整事实关联、保护、事件处置及导出尚未实现。导出、告警和 REDACT 的接口级验收暂不覆盖，产品交付状态仍为失败。 |

## OWASP Agentic 风险对照

按照 [OWASP Top 10 for Agentic Applications 2026](https://genai.owasp.org/top-10-for-agentic-applications-2026/) 映射现有边界。固定策略样例的通过项只覆盖该规则和数据集。下表的“暂不覆盖”适用于当前没有对应运行组件的风险面。

| 风险 | 局部控制 | 状态与残余风险 |
|---|---|---|
| ASI01 Agent Goal Hijack | 固定策略是确定性代码，知识库样例可被拒绝。 | **未验证**。没有可验证的文档/模型调用链、目标绑定及注入检测。 |
| ASI02 Tool Misuse & Exploitation | 决策查找已登记的同租户 Tool。 | **失败**。执行边界、绑定、schema、受控工具 allowlist 和下游计数缺失。 |
| ASI03 Identity & Privilege Abuse | 查询限定 tenant，直接同主体决定有检查。 | **失败**。身份、scope、RLS、写入隔离和角色分离缺失。 |
| ASI04 Agentic Supply Chain Vulnerabilities | npm 锁文件、Maven 依赖声明和固定示例可检查。 | **未验证**。发布工件扫描、工具来源及版本生命周期尚需证据。 |
| ASI05 Unexpected Code Execution | 当前源码无任意 shell、开放连接器和动态执行路径。 | **暂不覆盖执行组件**。实现工具代理后须验证命令白名单、参数限制和隔离。 |
| ASI06 Memory & Context Poisoning | 当前无持久 Agent 记忆，Span 摘要有部分字段处理。 | **未验证**。客户端 input/context 参与决策，检索或工具输出信任边界及持久上下文规则未实现。 |
| ASI07 Insecure Inter-Agent Communication | 当前无跨 Agent 消息组件。 | **暂不覆盖**。引入委派、Kafka 消费或 A2A 时补身份、完整性、租户及授权检查。 |
| ASI08 Cascading Failures | 本地写入使用事务，API readiness 检查数据库。 | **失败**。未实现事件恢复、重试语义和执行故障关闭验证，UI 会将故障误报为通过。 |
| ASI09 Human-Agent Trust Exploitation | 规则理由及审批记录可从 API 读取。 | **失败**。真实审批上下文被固定文案替代，虚假的证据通过、指标和在线状态会影响人工判断。 |
| ASI10 Rogue Agents | 未提供自主执行或委派组件。 | **暂不覆盖运行组件**。登记后停用门禁、撤销、异常告警和运行主体权限仍需实现及回归。 |

## 优先修复与完成标准

1. **发布前，平台和后端关闭全部 P0。** 把 demo 限定为显式启用的本机模式，补可信身份和授权、数据库租户写入约束、执行保护及审批门禁、可靠证据校验。复测认证/租户、拒绝/待批/过期/变更零副作用、并发追加及异常证据定位。真实数据、外部访问和安全验收声明均以这些复测通过为门槛。
2. **真实网页演示前，前后端关闭 P1-01–03。** 在发布候选的实际浏览器来源打通 Agent 列表、种子运行、决策、审批、真实时间线和证据。证明异常响应不会切换成结果成功，页面的待批、终态、关联 ID 和证据与同一次 API 运行一致。
3. **MVP 完成前，集成、治理和产品关闭 P1-04–07，跑完 K/I/F 全场景。** 用固定合成数据和可计数的下游模拟器，运行两次脚本，记录正常、阻断/审批和故障路径、审批/策略版本、决定/执行结果 ID、校验结果及带关联 ID 的页面证据。完成当前产品范围还需接入真实告警处置、证据导出及控制面；合同缺项由产品和安全负责人共同确定，受控演示的正式范围限制按 [安全发布门禁](../security/security-review.md) 记录。
4. **复测落档。** 在同一已标识的构建上记录生效配置、执行人、日期、退出码、关联 ID、UI 证据和负向副作用计数。P1 的任何范围例外需记录责任人、允许环境、合成数据限制、到期日及退出条件，仍开放的 P0 保持发布阻断。
