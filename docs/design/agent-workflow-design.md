# 大数据测试智能体工作流升级设计

- 状态：设计稿
- 依据：桌面《未来提升点.md》及当前 `deepseek-platform` 仓库实现
- 目标：将以会话和单次提示词为中心的 SQL 工作台，逐步升级为以目标数据表和可追溯测试流程为中心的智能测试平台

## 1. 背景与当前基线

当前项目将 DeepSeek Harness（DSH）封装为多用户 Web 平台，主要链路为：

```text
Vue 工作台
  → Spring Boot API / RuntimeRegistry
  → 每会话独立的 DSH 运行时
  → llm-proxy 注入平台模型 Key
  → DSH 事件落库并经 WebSocket 回流
```

现有基础能力包括：

- `backend/src/main/java/com/dsh/platform/runtime/RuntimeRegistry.java`：运行时启动、协议握手、会话请求、配额、空闲回收及审批路由。
- `backend/src/main/java/com/dsh/platform/runtime/JsonRpcConnection.java`：stdio 上的 JSON-RPC 2.0 通信。
- `backend/src/main/java/com/dsh/platform/event/EventService.java`、`backend/src/main/java/com/dsh/platform/ws/WsHub.java`：事件持久化与 WebSocket 推送。
- `frontend/src/projector.js`：将 DSH 事件投影成聊天界面，支持历史回放。
- `backend/src/main/java/com/dsh/platform/service/AnalysisRunService.java`：保存 SQL 工作区、流转图和事件位置快照。
- `backend/src/main/java/com/dsh/platform/service/SqlFlowService.java`：限制扫描范围后，用轻量正则提取表级 SQL 读写关系。

当前 `/api/sessions/{id}/messages` 仍以单次 prompt 为主要工作单元。SQL 解析只有表级关系，不是 AST 或字段级血缘。仓库当前也没有数据画像目录、测试数据工厂、断言执行器、结果比较器、日志分析器或工单连接器。因此这些能力需要作为后续模块建设，不能假设已有服务可直接调用。

## 2. 目标与非目标

### 2.1 目标

1. 把测试过程拆成有输入输出契约、可恢复、可审计的阶段。
2. 让画像风险、测试要点、断言及运行证据之间形成机器可检查的映射。
3. 建立 SQL AST 和字段级血缘能力，为目标表/字段入口提供确定性依据。
4. 将上下文组装、日志裁剪和历史摘要纳入平台控制，而不是依赖模型自行处理。
5. 将高风险动作置于人在回路审批下，并由确定性执行器裁决测试结果。
6. 保留现有 DSH Runtime、事件回放、管理认证及用户隔离基础设施。

### 2.2 非目标

- 第一阶段不替换 DSH，也不要求立即建设多 Agent 集群。
- 不允许 Agent 直接持有目标数据库凭证。
- 第一阶段不连接生产数据库，不执行写入或删除操作。
- 不将自然语言模型自报的“置信度”当作质量指标。
- 不把现有 `analysis_runs` 强行扩展成所有工作流状态的通用存储。

## 3. 设计原则

- **确定性优先**：解析、覆盖率计算、断言执行和结果比较由工具负责。
- **阶段化、产物版本化**：每阶段的输出可查看、修订、审批和重跑。
- **状态与聊天分离**：聊天用于沟通；正式确认和执行状态存为结构化数据。
- **按需构建上下文**：仅为当前阶段选择相关 SQL、画像、确认和证据。
- **默认安全关闭**：执行器从 dry-run 和只读权限开始；高风险动作显式授权。
- **结果可追溯**：每个结论均关联输入快照、产物版本、工具版本和运行证据。

## 4. 目标架构

```text
工作台
  ├─ 选择目标表 / 字段，或从 SQL 文件进入
  ├─ 查看阶段状态、血缘、覆盖缺口和执行证据
  └─ 修订并确认阶段产物
          │ REST + WebSocket
          ▼
Spring Boot 工作流编排层
  ├─ Workflow API / 状态机 / 幂等与并发控制
  ├─ Context Builder：AST 切片、画像选择、预算管理
  ├─ Agent Adapter：复用当前 DSH Runtime / LLM Proxy
  ├─ 确定性工具：SQL 解析、数据生成、断言、比较、日志过滤
  ├─ Approval Router：风险分类与人工确认
  └─ Workflow Store：阶段运行、产物版本、决策及证据
       │                                   │
       ▼                                   ▼
PostgreSQL + 文件存储              隔离执行器 / 数据源适配器
```

### 4.1 模块边界

| 模块 | 职责 |
|---|---|
| `workflow` | 工作流、阶段状态迁移、版本、幂等、重试和权限校验 |
| `metadata` | 表/字段目录、画像及其版本快照 |
| `sql` | 方言选择、AST 解析、表级/字段级血缘及诊断信息 |
| `context` | 按阶段选择输入，预算估算、裁剪和摘要追溯 |
| `agent` | 封装 DSH 调用、输出结构校验与有限修复 |
| `execution` | 沙箱作业、只读断言执行、超时和资源约束 |
| `approval` | 风险路由、人工签字、产物哈希绑定和审批失效判断 |
| `integration` | 后续接入日志、工单等外部系统 |

第一阶段可以继续使用单个 DSH 会话；平台服务负责明确地调用不同阶段，不需要先把系统拆成多个 Agent。

## 5. 工作流阶段与交互

| 阶段 | 主要输入 | 主要产物 | 人工门 |
|---|---|---|---|
| 要点设计 | AST 切片、目标表/字段、画像风险、用户说明 | 测试要点、隐含假设、风险清单 | 用户确认口径、周期、范围 |
| 数据生成 | 确认后的要点、画像分布、引用关系 | 数据集描述、边界样本和生成记录 | 人抽查边界覆盖 |
| 断言准备 | 测试要点、字段血缘、业务口径 | 断言 SQL、要点映射和风险分类 | 中高风险断言需确认 |
| 执行 | 已批准断言、数据集和环境 | 执行状态、扫描分区、行数、日志等证据 | 生产或写操作必须审批 |
| 结果比对 | 基准结果、被测结果、测试要点 | 差异明细、分类和覆盖率 | 人判断差异可接受性 |
| 日志分析 | 过滤后的日志、失败断言和证据 | 根因候选及证据引用 | 人验证根因假设 |
| 工单草稿 | 聚类后的失败项、复现信息和证据 | 工单草稿、severity 建议 | 人确认后才提交 |

阶段状态建议：

```text
DRAFT → RUNNING → WAITING_FOR_USER → READY → RUNNING_NEXT_STAGE → COMPLETED

RUNNING → FAILED / CANCELLED
上游产物有新版本 → 所有依赖该产物的下游阶段标记 STALE
```

每次重试生成新 attempt，不覆盖失败记录。若 SQL、画像快照或确认假设发生变化，相关阶段使用新的输入快照；下游旧结果不能继续显示为当前有效结果。

### 5.1 多轮会话状态

- DSH 对话可继续承接用户自然语言反馈，但聊天文字本身不等于批准。
- 用户的确认、否决、理由和修改必须保存为正式决策。
- 阶段运行时，从持久化的确认、产物和输入快照重新构造上下文，不依赖模型“记住”前序对话。
- 将用户编辑保存为新产物版本；不得静默覆盖 Agent 原始产物。

## 6. 结构化数据模型

所有 JSON 内容带 `schemaVersion`，以支持后续演进。生产 PostgreSQL 用 Flyway 管理迁移；当前 `dev` profile 使用 H2 并关闭 Flyway，因此实体新增后仍需执行 H2 启动验证。

### 6.1 `workflow_runs`

建议记录：

```text
id, user_id, session_id, target_table, target_fields_json,
sql_dialect, status, current_stage, version,
metadata_snapshot_id, created_at, updated_at
```

`version` 用于乐观锁或状态更新冲突检测。每个 API 都必须校验 `user_id` 归属。

### 6.2 `workflow_stage_runs`

```text
id, workflow_run_id, stage, attempt, status,
input_json, output_json, schema_version,
prompt_version, model_id, token_usage_json,
started_at, finished_at, error_json
```

`attempt` 单调递增。保存阶段输入快照可以还原“模型当时看到了什么”。

### 6.3 `workflow_artifacts`

```text
id, workflow_run_id, stage, artifact_type, version,
content_json, storage_path, content_hash,
created_by, created_at, supersedes_artifact_id
```

小型结构化结果可存数据库；大数据集、完整日志和大型 SQL 产物存文件或对象存储，数据库只存路径、哈希和摘要。

### 6.4 `workflow_decisions`

```text
id, workflow_run_id, artifact_id, decision,
assumptions_json, rationale, reviewer_id,
risk_level, artifact_hash, created_at
```

审批必须绑定 `artifact_hash`。审批之后产物内容一旦变化，原审批自动失效。

### 6.5 与现有记录的关系

- `analysis_runs` 保持当前 SQL 文件/DAG 历史回放用途。
- 可以新增可空 `workflow_run_id` 关联，不应将其改作阶段运行的唯一事实源。
- 当前 `approvals` 主要服务 DSH 发起的协议请求；工作流产物的业务确认应使用独立的 `workflow_decisions`。
- 事件仍由现有事件服务持久化并推送，新增 workflow 事件只增加结构化类型，不在聊天文本里编码状态。

## 7. SQL AST 与血缘

### 7.1 解析器设计

新增 `SqlParserProvider`，根据工作流 SQL 方言选择解析器。Hive/HQL 作为首个目标方言；若后续需要多方言，可评估 Calcite 或独立方言解析器。依赖选型前应以真实 SQL 样本验证语法覆盖和依赖冲突。

现有 `SqlFlowService` 正则解析可作为兼容性降级路径，但输出必须明确标记：

```json
{
  "parser": "regex-fallback",
  "level": "table",
  "warnings": ["字段级血缘不可用"]
}
```

不支持语法时返回明确诊断（方言、行列号、错误类型），不能静默伪造完整血缘。

### 7.2 统一 AST 输出

解析结果至少包含：

- 表：catalog、schema、表名、读写操作及源码位置。
- 字段：源字段、目标字段、表达式、别名、函数链和源码位置。
- CTE / 子查询：作用域、定义位置、引用次数和依赖。
- 作业：文件路径、文件哈希、语句序号、操作类型。
- 依赖边：表 → 作业、作业 → 表、源字段 → 目标字段。
- 诊断：解析器/方言版本、警告、未解析标识符和不支持语法。

### 7.3 表中心反向定位

1. 查询写入目标表的所有作业。
2. 沿依赖图反向遍历，并按拓扑序得到上游链路。
3. 有目标字段时，只选择影响这些字段的表达式路径。
4. 将带源码位置的相关 SQL 切片传入要点设计阶段。
5. 对循环依赖、多个生产路径和无法解析边显示歧义，要求用户选择或确认。

## 8. 画像与覆盖率

画像以结构化记录维护，建议包括：

```text
table / column
null_ratio
distinct_count 或基数区间
min / max / percentile / 分布摘要
分区波动及统计周期
profiled_at / source / version
```

工作流创建时固定画像快照。画像过期时明确提示，不得静默以旧数据支撑高风险结论。

覆盖率由平台确定性计算：

```text
画像风险 → 测试要点 → 断言 → 执行证据
```

- 每个高风险画像项必须关联至少一个要点。
- 每个要点必须关联断言，或明确标为“暂不可自动断言”并说明原因。
- 每条断言必须有执行结果，或有失败/跳过/未执行状态。
- 模型不能自行声明覆盖率；未映射项显示为覆盖缺口。

## 9. 上下文构建与日志过滤

新增 `ContextBuilder`，对每次阶段调用生成可审计的 context manifest：

1. 始终保留目标表/字段、用户确认和否决、当前产物版本、错误原文和证据引用。
2. 优先提供与目标字段相关的 AST 切片、画像风险和必要上下游依赖。
3. 日志先按任务进行确定性过滤，只把相关失败片段送入模型；完整日志另行存储。
4. 超预算时先做无损裁剪、分段和去重，再评估会话摘要。
5. 摘要关联原始 artifact ID、版本和哈希，不能取代结构化事实。
6. 记录 token 估算、裁剪原因、遗漏项和摘要版本，便于排查遗漏。

不按字符截断长 SQL，不把未经评估的日志剪枝工具作为核心依赖。日志过滤器通过 `LogFilter` 接口可替换，并使用真实日志样本做回归。

## 10. API 与前端

建议新增 API（最终路径需遵循现有 API 风格并通过接口评审）：

```text
POST /api/workflows
GET  /api/workflows
GET  /api/workflows/{id}
POST /api/workflows/{id}/stages/{stage}/run
GET  /api/workflows/{id}/stages/{stage}/runs
GET  /api/workflows/{id}/artifacts
POST /api/workflows/{id}/artifacts/{artifactId}/revise
POST /api/workflows/{id}/artifacts/{artifactId}/approve
POST /api/workflows/{id}/artifacts/{artifactId}/reject
POST /api/workflows/{id}/cancel
```

创建请求建议包含：

```json
{
  "sessionId": "uuid",
  "targetTable": "dws.sales_daily",
  "targetFields": ["gmv", "uv"],
  "sqlDialect": "hive",
  "profileSnapshotId": "optional-id",
  "sourceFiles": ["optional-file-id"],
  "description": "验证每日汇总口径"
}
```

运行阶段接口使用幂等键；异步作业返回 `202 Accepted` 和 stage-run ID，前端通过 API/WebSocket 订阅状态。服务端设置有界队列和并发额度，不让 HTTP 请求长时间等待模型执行。

建议新增 WebSocket 帧：

```text
workflow.status
workflow.stage.started
workflow.stage.completed
workflow.artifact.created
workflow.approval.required
workflow.coverage.updated
workflow.execution.evidence
```

前端继续使用事件驱动刷新，但工作流状态以结构化 API 数据为准。

### UI 布局建议

- **左栏**：表/字段选择与 SQL 文件库；补上当前尚未暴露的文件上传入口。
- **中栏**：表和字段血缘 DAG，区分解析级别、警告及未解析边。
- **右栏**：阶段步骤、产物版本、审核差异、确认和重新运行入口。
- **结果视图**：断言结果、差异分类、日志证据及工单草稿。

## 11. 执行安全与审批

风险规则由确定性策略初判，允许管理员配置：

- **低风险**：只读行数、空值率等检查，且使用已批准的模板。
- **中风险**：业务口径、JOIN 膨胀或高扫描量断言，执行前要求确认。
- **高风险**：写入/删除、核心对账表、权限隔离相关操作，需要独立审查和人工签字。

执行器与 DSH 会话容器分离：

- 数据库凭证不进入模型上下文、浏览器或 DSH 容器。
- 先使用 dry-run 和只读账号；后续写操作默认关闭。
- 设置查询超时、扫描量、并发、输出行数及存储配额。
- 未审批、审批已过期或产物哈希不匹配时，执行器拒绝运行。
- 执行证据至少包含执行器版本、环境、SQL/产物哈希、开始结束时间、状态和日志引用。

## 12. 质量属性与验收

### 安全与隔离

- 所有工作流、产物、执行记录均进行用户归属校验。
- 任何用户都不能通过 UUID 猜测访问其他用户的工作流。
- 执行器无法访问未授权数据源或执行未批准写操作。

### 可恢复与一致性

- 阶段请求幂等；重复提交不产生重复执行。
- 服务重启后 RUNNING 阶段可识别为中断并安全恢复或标记失败。
- 上游产物变化会让依赖阶段失效。
- 历史产物、审批与运行证据不可被新版本静默覆盖。

### 可验证

- SQL parser 有不同方言的固定样本与回归测试。
- 状态机、审批失效、幂等、越权和用户隔离均有自动化测试。
- 确定性覆盖率测试覆盖完整/部分/遗漏映射。
- E2E 验证从创建工作流到审批、运行和查看证据的关键流程。

## 13. 分期路线

### 阶段一：结构化工作流底座（1–2 个迭代）

- 增加工作流、阶段运行、产物版本和决策存储。
- 将要点设计、数据/断言候选拆成可单独运行的阶段。
- 加入输出 JSON Schema 校验和有限修复。
- 支持用户确认、修订、刷新恢复和历史回看。
- 不接生产执行器。

### 阶段二：AST 与表中心入口（2–3 个迭代）

- 确定 Hive/HQL 支持范围和 parser 依赖。
- 增加字段级血缘、源码位置和解析诊断。
- 建立表/字段目录导入与目标表选择。
- 按目标字段生成上下文切片。

### 阶段三：审查、审批与确定性执行（3–4 个迭代）

- 增加独立 reviewer（只读、独立上下文）。
- 接入隔离执行器，先 dry-run 和只读断言。
- 将覆盖检查、结果比较与证据存储做成确定性服务。
- 高风险动作必须经过审批。

### 阶段四：画像闭环与运营能力

- 导入画像并固定快照版本。
- 实现画像→要点→断言→证据的覆盖面板。
- 增加日志根因候选和工单草稿，提交前由人确认。
- 对长期未使用画像维度和未覆盖风险给出提示。

## 14. 主要风险

- **解析器兼容性**：必须以真实团队 SQL 样本确定方言和覆盖边界。
- **画像质量**：展示来源与时效；过期画像不能支撑无提示的高风险结论。
- **语义正确性**：JSON Schema 只保证结构，不保证业务口径正确。
- **执行安全**：执行器是新风险面，不能与 DSH 容器或平台密钥混用。
- **范围膨胀**：先完成阶段状态和版本化，再决定多 Agent、画像和执行器的建设顺序。
