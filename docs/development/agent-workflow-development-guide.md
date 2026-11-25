# Agent 工作流升级开发指南

- 状态：实施指南（基于 `docs/design/agent-workflow-design.md`）
- 当前技术栈：Java 17 / Spring Boot 3、PostgreSQL + Flyway、Vue 3 + Vite、DSH Runtime
- 开发原则：按阶段交付；先完成持久化状态和只读人工确认，再扩展 AST、画像和执行。

## 1. 开发环境

项目根目录为 `deepseek-platform`。本地开发 profile 使用 H2 和 mock runtime，不需要 Docker 或真实模型 Key：

```powershell
# 后端
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"

# 新终端启动前端
cd frontend
npm install
npm run dev
```

建议使用 JDK 17、Maven 3.9.x 和 Node.js 22（与当前容器构建版本保持一致）。默认地址：

- 工作台：`http://localhost:5173`
- 管理后台：`http://localhost:5173/admin`
- 后端健康检查：`http://localhost:8080/api/health`
- dev 管理令牌：`dev-admin-token`（仅本地演示使用）

生产配置与本地开发配置不可混用；不要将 dev 管理令牌用于任何共享或生产环境。

## 1.1 当前已实现的 MVP 边界

当前实现覆盖阶段一的工作流底座与前两个人机协作阶段：

- 工作流绑定一个已有会话，支持可选目标表、字段、SQL 方言和描述。
- 阶段为 `TEST_POINTS`、`ASSERTIONS`；阶段任务异步运行并持久化 attempt。
- DSH 输出经过 JSON 结构校验；mock profile 会返回可验证的固定样例。
- 产物支持版本化、用户修订、确认和驳回；审批绑定产物哈希。
- 测试要点中的 `assumptions` 和 `unresolvedQuestions` 必须全部标记为 `CONFIRMED` 才能通过确认门。
- 断言引用必须指向已确认的测试要点；要点更新会使现有断言产物失效。
- 异步队列有界，stage API 支持 `Idempotency-Key`；服务重启时将遗留运行标记为可重试失败。
- 工作台“测试工作流”抽屉展示工作流、阶段状态、产物 JSON 和人工确认操作。

当前**不会**执行断言 SQL，不连接目标数据库；尚未实现 AST/字段级血缘、元数据画像、数据生成器、独立 Reviewer、日志分析和工单集成。UI 中会明确显示这一边界。

接口冒烟流程（先在 `/login` 使用账号登录，再对当前用户自己的会话操作）：

```http
POST /api/workflows
Content-Type: application/json

{"sessionId":"<session-id>","targetTable":"dws.sales_daily",
 "targetFields":["gmv","uv"],"sqlDialect":"hive","description":"验证每日汇总"}
```

```http
POST /api/workflows/<workflow-id>/stages/TEST_POINTS/run
Idempotency-Key: <unique-key>
```

阶段完成后从 `GET /api/workflows/<workflow-id>` 获取最新产物，显式调用
`POST /api/workflows/<workflow-id>/artifacts/<artifact-id>/approve` 或 `/reject`。
确认测试要点后才能运行 `ASSERTIONS` 阶段。再次使用相同幂等键会返回原 stage run，不创建新 attempt。

## 2. 代码分层与改动边界

建议遵循现有 Spring package 结构：

```text
backend/src/main/java/com/dsh/platform/
  workflow/      工作流 API、编排器、阶段 handler、状态机
  metadata/      表目录、画像、快照及导入服务
  sql/           方言解析、AST 标准模型和血缘服务
  context/       阶段输入构建、token 预算和日志过滤
  execution/     隔离执行器接口与只读适配器
  domain/        JPA entities
  repo/          Spring Data repositories
  service/       可复用业务服务
```

实际建包时优先匹配仓库现有的 `domain`、`repo`、`service`、`web` 分层；不要为追求目录图而一次性搬迁现有类。

### 必须保留的边界

- `RuntimeRegistry` 继续管理 DSH 生命周期；工作流服务通过已有 runtime 抽象调用 Agent，不直接操作容器。
- `EventService` 继续负责会话事件持久化与推送。工作流事件可通过独立 publisher 产生结构化通知。
- `AnalysisRunService` 继续服务 SQL 执行历史，不让它成为 workflow stage 的数据库。
- 数据库执行与 DSH runtime 分离；任何数据库凭据不能作为 DSH 环境变量下发。

## 3. 开发顺序与任务拆分

### 里程碑 0：接口契约与样本准备

1. 收集真实 HQL 样本、代表性画像和测试人员的确认流程。
2. 确认 workflow 阶段名、状态名、artifact schemaVersion 和 API 错误格式。
3. 确定首阶段范围：建议先交付要点草案、用户确认和断言草案，不做数据库执行。
4. 建立样本数据脱敏规则，不能将真实密钥、生产数据或凭据放入测试样本。

**完成条件：**接口契约评审通过；有明确的 MVP 不做事项；测试样本有来源和预期结果。

### 里程碑 1：持久化工作流底座

1. 增加 `WorkflowRunEntity`、`WorkflowStageRunEntity`、`WorkflowArtifactEntity` 和 `WorkflowDecisionEntity`。
2. 编写 Flyway 新迁移（建议 `V3__workflow_runs.sql`，如已有迁移则顺延版本）。
3. 为用户归属、阶段 attempt、产物版本和常用列表查询加索引。
4. 新增 `WorkflowRepository` 等 repository，所有读写查询均携带 `userId`。
5. 编写状态机纯函数与乐观锁/并发冲突测试。
6. 在 dev profile 启动验证 H2 schema；在 PostgreSQL 环境验证 Flyway migration。

迁移约束：

- 保留现有表和数据；不通过重建库解决 migration 问题。
- 大字段优先用 text/JSON 序列化方案；选择 JSONB 前验证实体映射、迁移和查询要求。
- 不在 migration 中写入真实 token、Key 或用户数据。

### 里程碑 2：阶段编排与 API

建议服务接口：

```java
WorkflowRun create(UUID userId, CreateWorkflowRequest request);
WorkflowRun get(UUID userId, UUID workflowId);
StageRun startStage(UUID userId, UUID workflowId, Stage stage, String idempotencyKey);
WorkflowArtifact reviseArtifact(UUID userId, UUID workflowId, UUID artifactId, RevisionRequest request);
WorkflowDecision decide(UUID userId, UUID workflowId, UUID artifactId, DecisionRequest request);
```

执行约定：

- Controller 负责请求校验、认证用户提取、HTTP 状态码和 DTO 转换。
- Service 负责权限、状态转换、幂等与事务边界。
- 阶段处理器通过统一接口运行，例如 `StageHandler.run(StageContext)`。
- 不在 Controller 的 HTTP 线程里等待模型完成；提交阶段后返回 202 和 stage-run ID。
- 使用有界 `TaskExecutor`，给出最大并发和拒绝策略；不能无限创建后台线程。
- 长任务开始前先原子地将 stage run 从待运行改成 RUNNING。重复请求通过幂等键返回同一执行结果。
- 阶段异常保存类型、可展示错误和内部诊断 ID；不要把内部堆栈、凭据或 prompt 原文返回给普通用户。

错误类型建议：

```text
workflow_not_found
invalid_stage_transition
stage_already_running
artifact_stale
approval_required
approval_invalidated
idempotency_conflict
stage_output_invalid
```

### 里程碑 3：结构化 Agent 输出

1. 为每个阶段定义输入/输出 JSON Schema，并将 Schema 版本写入 stage run。
2. Prompt 由服务端模板构造，用户文本作为数据字段传入，不拼接成控制指令。
3. 解析 DSH 输出后执行 JSON Schema 校验。
4. 校验失败时允许有限次数的格式修复；仍失败则记录 invalid output 并呈现重试入口。
5. 将 Agent 生成结果保存成新 artifact；用户编辑生成新的 artifact 版本。
6. 保存模型 ID、模板版本、输入 manifest 和 token 估算，保证可复现审计。

阶段一的要点建议结构：

```json
{
  "schemaVersion": 1,
  "assumptions": [
    {
      "id": "assumption-1",
      "statement": "业务日期按分区字段 dt 解释",
      "status": "NEEDS_CONFIRMATION"
    }
  ],
  "testPoints": [
    {
      "id": "point-1",
      "description": "金额为空或小于等于零时的处理",
      "risk": "MEDIUM",
      "targetFields": ["amount"],
      "profileRiskIds": [],
      "assertionIds": []
    }
  ],
  "unresolvedQuestions": []
}
```

### 里程碑 4：前端工作流体验

1. 在现有 Pinia store 中新增 workflow state，和会话聊天 state 分开。
2. 页面加载时获取 workflow 详情、阶段 attempt 和 artifact。
3. WebSocket 只用于快速更新；刷新后以 REST 返回的持久状态为准。
4. 显示每阶段状态、版本号、失败原因、待确认项、过期状态和重试入口。
5. 只有明确点击确认/驳回后才调用 decision API。
6. 避免把管理员 token 或用户 token写入新的页面存储逻辑。
7. 完成工作流核心 UI 后，再补文件上传入口与表中心导航。

### 里程碑 5：SQL AST 与表中心入口

1. 在加入解析依赖前，选定真实样本集和希望支持的 HQL 语法子集。
2. 定义解析器 SPI 和 AST 标准模型，不让 controller 或 UI 直接依赖第三方 parser 类型。
3. 解析失败需返回源文件、行列号和错误，不允许把正则猜测标为 AST 结果。
4. 对 CTE、嵌套子查询、别名、字段表达式、引用标识符、注释和常用函数建立回归用例。
5. 第一版只对确定性解析成功的语句显示字段级血缘；对降级结果明确标注 table-only。
6. 目标表入口依赖 Catalog/血缘索引；在没有导入血缘时提供 SQL 工作区兼容入口。

### 里程碑 6：确定性执行与外部集成

该里程碑应单独进行安全评审：

1. 定义 `ExecutionProvider`，MVP 实现 dry-run 或只读数据库断言。
2. 通过服务端 secret 管理凭据，短时注入执行器，不写入 artifact、日志或 WS 帧。
3. 配置查询超时、资源、扫描、结果集大小和租户并发上限。
4. 校验 artifact hash 和决策状态后才允许运行。
5. 保存不可变执行证据，再由比对服务计算结果。
6. 工单连接器先生成草稿；外部提交需要显式用户确认。

## 4. API 开发约定

推荐路径详见设计文档。实现时遵守：

- 所有 workflow 路径先通过已登录用户身份；不能仅凭 workflow UUID 授权。
- 创建、运行、审批和取消写操作记录 audit log。
- 长任务用 202 响应，包含 `stageRunId` 和轮询/订阅提示。
- 对状态冲突返回 409；用户无权访问或资源不存在时沿用当前跨用户 404 策略。
- `Idempotency-Key` 与用户、workflow、stage 一起限定作用域。
- 列表需分页；阶段历史和 artifact 查询有上限。
- 请求体字段通过 Bean Validation 验证长度、枚举、ID 数量及字段名格式。
- 不能把 Key、完整敏感日志或未授权文件内容写进错误信息。

## 5. 测试计划

当前仓库未见自动化测试文件。新增能力应先建立可运行的测试基础。

### 单元测试

- 阶段状态转换：允许/拒绝的转移、取消、失败和过期传播。
- 幂等：相同 Key 重复提交不重复执行；不同输入复用 Key 返回冲突。
- 覆盖率：完整覆盖、部分覆盖、无效映射和未执行断言。
- ContextBuilder：保留确认和错误原文，超预算后能追溯裁剪清单。
- SQL parser：基于固定样本的 AST、字段映射和诊断。
- Artifact hash：内容变更后审批失效。

### 集成测试

- H2 dev profile 下的 repository/service/API 测试。
- PostgreSQL 上执行 Flyway migration 和 repository 查询测试。
- 两个不同用户访问同一 workflow/artifact，预期为 404。
- DSH/mock runtime 的阶段输入输出及错误恢复。
- WebSocket 事件与 REST 最终状态一致。

### E2E 测试

```text
创建用户/会话
→ 选择目标表或 SQL 工作区
→ 创建 workflow
→ 运行要点阶段
→ 修改并确认 artifact
→ 运行断言草案
→ 刷新页面恢复状态
→ 验证覆盖缺口和审计记录
```

首阶段 E2E 不应依赖真实 API Key 或生产数据库。真实模型和执行器测试需单独配置、单独标识，不得成为默认 CI 的外部依赖。

## 6. 日志、审计和可观测性

每次 stage run 至少记录：

- workflow ID、stage-run ID、attempt、user ID。
- 当前状态、开始/结束时间、执行耗时。
- DSH/model/template/schema 版本。
- 输入 artifact 和文件哈希、画像快照 ID。
- token 估算和上下文裁剪摘要。
- 错误类别、内部 trace/request ID。

日志严禁包含：明文访问令牌、模型 Key、数据库凭据、完整 cookie。用户提交的敏感 SQL/日志应遵循现有数据保留和租户隔离规则。

建议监控：

- 阶段成功率、失败率、平均和 P95 耗时。
- 阶段队列长度、拒绝数、重试数。
- 输出 schema 校验失败率。
- AST 解析成功率及降级比例。
- 画像映射缺口、断言未执行比例。
- 执行器超时、配额拒绝和审批等待时间。

## 7. 发布与兼容策略

- 增量增加迁移和 API，不破坏现有会话、文件和 `analysis_runs`。
- 新功能先通过配置开关限制用户或环境；默认不启动真实执行器。
- 新前端可兼容无 workflow 的旧会话；旧执行历史保持可读。
- 新 stage 状态和 artifact schema 带版本；迁移旧数据时不要伪造阶段历史。
- 发布顺序：数据库迁移 → 后端兼容 API → 前端 → 小范围开启 → 观察指标 → 扩大范围。
- 回滚时先关闭新工作流入口；不要删除已经产生的 stage run 和 artifact。

## 8. Definition of Done

一个阶段功能进入可交付状态前需满足：

- API 权限与用户隔离测试通过。
- 状态迁移、重试、幂等和并发冲突测试通过。
- PostgreSQL Flyway 与 H2 dev 启动均通过。
- 前端刷新/重连后状态与数据库一致。
- 所有模型输出通过结构校验并保存版本。
- 错误和日志不泄露凭据。
- 文档更新，列明配置、已知限制和回滚方式。
- 执行能力未通过专项安全评审前保持关闭。
