# 门户模块设计：凭证、归档、回归与预留页面

- 状态：已实施（阶段一）
- 关联：`docs/design/agent-workflow-design.md`
- 目标：在现有 SQL 工作台上增加统一左侧导航，形成“凭证配置 → 智能测试 → 归档 → 回归计划 → 执行历史”的可追溯闭环，并为沙箱执行、运营统计保留页面入口。

## 1. 导航与信息架构

| 菜单 | 路由 | 实施状态 | 说明 |
|---|---|---|---|
| 凭证配置 | `/credentials` | 已实现 | 用户自定义大模型 Token、SSH 公钥 |
| 智能测试 | `/test` | 已实现并增强 | 现有工作台 + 测试工作流 + 产物归档 |
| 回归测试 | `/regression` | 已实现（dry-run） | 归档引用、执行计划、通知配置、计划与执行历史 |
| 沙箱执行 | `/sandbox` | 占位页 | 后续接入隔离执行器、只读断言执行 |
| 运营统计 | `/operations` | 占位页 | 后续接入趋势、覆盖率、失败聚类 |

`/` 重定向到 `/test`；`/login` 为账号登录页；`/admin` 保持独立管理页。历史 `/u/<token>` bearer 登录链接不再签发，旧链接只会跳转账号登录页。

应用级顶部导航由 `AppShell` 提供，默认只显示图标，当前页面所在项默认展开图标和文字，其余项在鼠标悬浮时展开；智能测试页面保留原有三栏布局，仅把认证与初始化上提到 Shell。

## 2. 用户账号与数据归属

- 管理员在 `/admin` 创建用户，提供唯一用户名并生成一次性临时密码；首次登录必须修改密码。
- 管理员可为已有用户设置/重置用户名和临时密码，也可停用/启用用户。重置密码、停用用户会撤销该用户的现有会话 Cookie。
- 密码使用 PBKDF2-HMAC-SHA256（每用户随机 salt）存储；临时密码只在创建/重置响应中返回一次。
- 用户使用用户名/密码登录后，服务端签发 30 天 HttpOnly、SameSite=Lax session cookie；原始 session token 不暴露给前端脚本，也不通过 URL 查询参数或 `X-Platform-Token` 登录。
- 工作流、测试场景/产物、SQL 分析历史、归档、回归计划/运行和会话均沿用 `user_id` 隔离。为既有用户设置账号只更新同一用户记录，不迁移或重建其历史数据。
- 历史访问链接在数据库迁移时撤销，`/u/<token>` 不再提供登录。

## 3. 管理后台用量统计

- 用户列表展示近 30 天 Token 总量；点击用户进入用量趋势，可切换近 30 天和近 180 天。
- 数据来自上游 Anthropic Messages `usage` 字段，由 llm-proxy 按成功响应上报用户 ID、输入/输出、缓存读/写 Token；不存储 Prompt 或 Completion。
- 按 `Asia/Shanghai` 自然日分组，图表补齐无使用的日期。总量为 input + output + cache-read + cache-creation。
- `llm_usage_events` 以 request UUID 去重，保留 request 级 token 数，后台按日聚合；用户删除通过 FK 清除对应 usage 记录。
- 每日定时清理超过 365 天的明细，保留超过近 6 个月图表所需的回看窗口。
- 当前显示 Token 数，不换算费用；只统计上游成功响应且返回 usage 的请求。非流式 JSON 响应超过 proxy 捕获上限时不会计入。

## 4. 凭证配置

### 2.1 大模型 Token

- 每个用户一条有效凭证，按 `user_id` 唯一。
- 字段：`provider`、`base_url`、`model`、`key_hint`、`secret_cipher`、`updated_at`。
- 写入时用 AES-256-GCM 加密，密钥来自 `platform.credentials.encryption-key`；未配置时回退到 `platform.proxy.signing-secret` 的 SHA-256 派生值并向日志告警。
- 读取接口只返回 `keyHint`（形如 `sk-***abcd`）、供应商和更新时间，**不返回明文或密文**。
- 密文格式：`base64(iv):base64(ciphertext+tag)`，每次加密使用新的 12 字节随机 IV。
- 该 Token 当前只作为用户级配置保存，尚未注入真实 DSH 调用链路；在页面和文档中明确标注。

### 2.2 SSH 公钥

- 支持多条，按 `(user_id, fingerprint)` 唯一。
- 只接收公钥，不接收私钥。
- 校验：算法前缀必须是 OpenSSH 支持类型（`ssh-rsa`、`ssh-ed25519`、`ecdsa-sha2-*`、`sk-*`），Base64 必须可解码。
- 指纹按 OpenSSH 规则计算：`SHA256:` + Base64(SHA-256(公钥 blob))，去掉补位 `=`。
- 删除按用户隔离；接口不返回私钥相关内容。

## 5. 智能测试归档

### 3.1 归档来源

归档只能由**已确认**的工作流产物生成：

- 最新 `TEST_POINTS` 产物必须是 `APPROVED`；
- 最新 `ASSERTIONS` 产物必须是 `APPROVED`，且断言 SQL 通过只读安全检查；
- 断言到测试要点的引用必须仍然成立。

归档是**不可变快照**：保存产物 ID、版本、内容哈希和完整 JSON 内容，同时快照会话工作区内 UTF-8 编码的 SQL/CSV/TSV/JSON/JSONL/TXT 测试数据文件及 SHA-256（单文件最多 1 MiB、总量最多 10 MiB）。归档内容不会随工作流或文件后续修改而改变。当前通过门槛是产物人工确认 + 只读安全扫描，不代表已经连接数据库完成真实测试。

### 3.2 数据模型

`test_archives` 关键字段：

- `workflow_run_id`、`session_id`：来源追溯；
- `target_table`、`target_fields_json`、`sql_dialect`：执行上下文；
- `points_artifact_id / points_version / points_hash`；
- `assertions_artifact_id / assertions_version / assertions_hash`；
- `point_count`、`assertion_count`、`workspace_file_count`：列表展示；
- `snapshot_json`：归档时的完整产物及工作区测试数据文件快照；
- `name` 在用户内唯一，删除被回归计划引用的归档会返回冲突。
- 归档库列表服务端分页（`page`/`size`）并按 `createdAt` 降序；支持按名称和目标表搜索（`q`），前端提供卡片/表格视图切换。

### 3.3 交互

- 智能测试工作流详情中出现“归档”按钮，仅在测试要点和断言都已确认时可用。
- 归档对话框填写名称和说明，成功后提示可到回归测试引用。
- 回归测试页面直接读取归档库并用于计划配置。

## 6. 回归测试

### 4.1 执行计划

`regression_plans` 字段：

- `archive_id`：引用一个归档快照；
- `name`（用户内唯一）、`cron_expression`、`timezone`；
- `enabled`：手动禁用后不再自动触发；
- `notification_channel`：`NONE | WEBHOOK | EMAIL`；
- `notification_target_cipher / notification_target_hint`：Webhook URL 或邮箱，加密存储，仅返回脱敏提示；
- `last_run_at`：调度去重与下次运行时间计算依据。

Cron 采用 Spring 六段式（秒 分 时 日 月 周），兼容用户输入的五段式（自动补 `0 `）。时区默认 `Asia/Shanghai`。

调度器每 30 秒扫描一次启用计划，用“上次运行时间之后的下一个触发点”判断是否到期；触发前先写入 `last_run_at`，避免同一实例重复触发。当前按单实例部署设计。

### 4.2 执行记录

`regression_runs` 字段：

- `plan_id / user_id / archive_id`；
- `status`：`QUEUED | RUNNING | SUCCEEDED | FAILED | CANCELLED`；
- `mode`：当前固定 `DRY_RUN`；
- `trigger_type`：`MANUAL | SCHEDULE`；
- `summary_json`：断言逐条结果和汇总；
- `notification_status / notification_message`：通知投递结果；
- `created_at / started_at / finished_at`。

每次执行都新建记录，不覆盖历史。计划详情展示该计划的全部执行历史，另有全局最近执行列表。

### 4.3 首版执行语义（重要）

当前仓库没有数据库执行器和沙箱，首版回归执行明确为 **dry-run 安全扫描**，不连接任何数据库：

1. 比对归档工作区快照与原会话当前 SQL/测试数据文件，记录新增、修改和删除；
2. 文件变化以警告标记在执行记录中，但不取消或阻断本次回归；
3. 逐条读取归档中的断言；
4. 校验 SQL 为单条只读语句（`SELECT` / `WITH` 开头）；
5. 拒绝包含 `INSERT / UPDATE / DELETE / MERGE / DROP / ALTER / CREATE / TRUNCATE / GRANT / CALL / EXECUTE / OVERWRITE` 等写操作关键词的语句；
6. 输出每条断言的 `PASS（通过安全检查）/ BLOCKED（被拦截）`；
7. 所有断言通过安全检查时记为 `SUCCEEDED`，任一条被拦截记为 `FAILED`。工作区文件变更本身不影响此状态。

页面必须显示“DRY_RUN / 未连接数据库”，不能把安全扫描表述为真实测试通过。真实执行将在沙箱执行模块接入。

### 4.4 通知

- `WEBHOOK`：完成后 POST JSON 摘要到配置地址，连接/读取超时 5 秒，结果写入执行记录。默认拒绝 localhost、回环、私有和链路本地地址以防 SSRF；本地开发可通过 `platform.regression.allow-private-webhooks=true` 放开。
- `EMAIL`：当前未接入 SMTP，记录为 `NOT_CONFIGURED`，不伪装为已发送。
- `NONE`：记录为 `SKIPPED`。

## 7. 安全与隔离

- 所有新接口都以 `CurrentUser` 为用户边界，查询必须带 `user_id`。
- 凭证与通知目标加密存储；列表只返回脱敏信息；密钥不写日志、不进审计详情。
- 归档和执行记录通过用户校验后才能读取。
- 关键操作记录审计：凭证保存/删除、归档创建/删除、计划创建/修改/删除、手动触发。
- 前端对未认证用户统一展示账号登录入口。

## 8. 视觉规范（Stripe 风格）

界面按 Stripe 风格统一为以下令牌（`frontend/src/styles.css`）：

- 主色 `#635bff`，渐变辅助色 `#7a73ff`、`#00d4ff`；标题与正文使用深海军蓝 `#0a2540`，次级文字 `#425466`，浅底 `#f6f9fc`。
- 标题字体 `Bricolage Grotesque`，正文 `Albert Sans`，均提供系统字体回退；中文回退到系统无衬线字体。
- 按钮圆角 8px，主按钮带紫色柔和投影；卡片圆角 12px，双层柔和阴影；输入框聚焦时使用紫色 1px 内描边与 3px 光晕。
- 顶部导航为半透明白底 + 模糊，当前项使用浅紫底和深紫文字；卡片与归档项在 hover 时轻微上浮。
- 动效统一为 150–250ms ease，避免夸张缩放；表格、弹窗和抽屉沿用同一组圆角与阴影。

## 9. 后续里程碑

1. 将用户模型 Token 接入 llm-proxy 的按用户路由。
2. SSH 公钥用于沙箱 Git/跳板机访问，需增加用途标签与审批。
3. 沙箱执行模块实现真实只读断言执行、超时、资源限制和结果证据。
4. 回归执行支持并行、重试、失败聚类和通知模板。
5. 运营统计汇总覆盖率、失败趋势、计划稳定性和人工确认耗时。
