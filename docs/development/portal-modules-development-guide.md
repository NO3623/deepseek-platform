# 门户模块开发指南

- 状态：与当前代码同步
- 关联设计：`docs/design/portal-modules-design.md`
- 技术栈：Java 17 / Spring Boot 3.3、Vue 3 + Vite + Element Plus、H2（dev）/ PostgreSQL（生产）

## 1. 本地开发

```powershell
# 后端（dev：H2 + mock runtime）
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"

# 前端
cd frontend
npm install
npm run dev
```

默认地址：

- 门户：`http://localhost:5173/test`（`/` 自动跳转）
- 凭证：`http://localhost:5173/credentials`
- 回归：`http://localhost:5173/regression`
- 管理后台：`http://localhost:5173/admin`
- dev 管理令牌：`dev-admin-token`

用户通过 `/login` 使用管理员分配的用户名/临时密码登录；首次登录强制改密。dev 使用 `ddl-auto: update`，新增实体自动建表；PostgreSQL 使用 Flyway `V3`–`V7` 迁移。

### 管理后台 Token 用量

管理后台用户列表包含近 30 天 Token 总量，点击用户可查看近 30 天或近 180 天的每日趋势。

| 方法 | 路径 | 用途 |
|---|---|---|
| `GET` | `/api/admin/users` | 用户列表额外返回 `tokenUsage30d` |
| `GET` | `/api/admin/users/{id}/usage?days=30` | 近 30 天每日聚合 |
| `GET` | `/api/admin/users/{id}/usage?days=180` | 近 180 天每日聚合 |
| `POST` | `/api/admin/usage` | llm-proxy 内部上报单次 usage，仅 X-Admin-Token 可调用 |

内部 usage 请求字段为 `requestId`、`userId`、`inputTokens`、`outputTokens`、`cacheReadInputTokens`、`cacheCreationInputTokens`。requestId 是 proxy 每次上游请求生成的 UUID，用于去重。数据以 `Asia/Shanghai` 自然日落入 `llm_usage_events`，再由 API 按日汇总并补齐零值日期；Prompt、Completion 内容不会保存。

上报仅依据上游成功的 Anthropic Messages 响应中的 `usage`。总 Token 计算为输入 + 输出 + cache read + cache creation；目前是 Token 数统计，不包含供应商计费换算。若非流式 JSON 响应超过 llm-proxy 的 8 MiB 捕获上限，则跳过该请求的 usage 记录。
usage 明细定时清理保留 365 天，足以支持当前的 180 天趋势窗口。

### 用户账号管理

管理员通过 `PLATFORM_ADMIN_TOKEN` 访问管理后台。创建用户时填写显示名称、用户名和并发上限，服务端生成一次性临时密码；临时密码必须安全交付，不会在后续列表中回显。既有用户可通过“设置账号”补用户名并生成初始密码；密码重置和用户停用会撤销该用户的活动 session token。

用户接口：

| 方法 | 路径 | 用途 |
|---|---|---|
| `POST` | `/api/auth/login` | 用户名/密码登录并设置 HttpOnly session cookie |
| `POST` | `/api/auth/change-password` | 修改密码；首登前其他用户 API 会被拒绝 |
| `POST` | `/api/auth/logout` | 撤销当前会话并清除 Cookie |
| `GET` | `/api/me` | 返回当前用户资料（含 `mustChangePassword`） |

密码哈希为 PBKDF2-HMAC-SHA256；登录有每 IP/账号失败次数限制。session cookie 30 天过期，服务端不接受 URL 参数或 `X-Platform-Token` 作为用户登录方式。旧 `/u/<token>` 链接会跳转到账号登录页，V7 迁移撤销旧链接和旧 Cookie。

创建/重置临时密码后，用户数据仍绑定原 `user_id`：会话、工作流/测试场景、分析历史、归档和回归历史不迁移。旧账号的 `username` 为空时，需要管理员先为该账号设置用户名和临时密码。

如果后端不在 8080（例如端口被占用），启动前端时覆盖代理目标：

```powershell
$env:VITE_BACKEND_URL = "http://localhost:18080"
npm run dev
```


## 2. 代码结构

```text
backend/src/main/java/com/dsh/platform/
  portal/                 门户模块 DTO、加密、业务服务
    PortalDtos.java
    SecretCipher.java
    CredentialService.java
    ArchiveService.java
    RegressionService.java
    RegressionRunner.java
    SqlSafetyChecker.java
    NotificationSender.java
    RegressionScheduler.java
  domain/                 UserLlmCredentialEntity、UserSshKeyEntity、
                          TestArchiveEntity、RegressionPlanEntity、RegressionRunEntity
  repo/                   对应 Repository
  web/                    CredentialController、ArchiveController、RegressionController

frontend/src/
  components/AppShell.vue         顶部导航（图标悬浮展开）+ 认证外壳
  views/CredentialsView.vue
  views/RegressionView.vue
  views/SandboxView.vue
  views/OperationsView.vue
  components/WorkflowPanel.vue    增加“归档”入口
  api.js / router.js / stores/platform.js
```

## 3. 配置项

`application-dev.yml` 已提供可运行默认值；生产通过环境变量覆盖：

| 配置 | 环境变量 | 默认 | 说明 |
|---|---|---|---|
| `platform.credentials.encryption-key` | `PLATFORM_CREDENTIAL_KEY` | 空 | 为空时回退到 proxy signing secret 派生 |
| `platform.regression.allow-private-webhooks` | `PLATFORM_ALLOW_PRIVATE_WEBHOOKS` | `false` | 仅本地联调时允许 localhost/私网 Webhook |

生产建议显式设置 `PLATFORM_CREDENTIAL_KEY`，更换后旧密文将无法解密，需要用户重新填写。

## 4. API 约定

所有接口返回 JSON，认证依赖现有 `dsh_token` Cookie。`401` 表示访问令牌无效。

### 4.1 凭证

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/credentials/llm` | 当前状态（不返回密钥） |
| `PUT` | `/api/credentials/llm` | 保存/更新模型 Token |
| `DELETE` | `/api/credentials/llm` | 删除模型凭证 |
| `GET` | `/api/credentials/ssh-keys` | 公钥列表 |
| `POST` | `/api/credentials/ssh-keys` | 添加公钥 |
| `DELETE` | `/api/credentials/ssh-keys/{id}` | 删除公钥 |

保存模型凭证请求：

```json
{"provider":"OPENCODE_GO","baseUrl":"https://opencode.ai/inference/go","model":"deepseek-v4.1-flash","apiKey":"sk-..."}
```

响应：

```json
{"configured":true,"provider":"OPENCODE_GO","baseUrl":"https://opencode.ai/inference/go",
 "model":"deepseek-v4.1-flash","keyHint":"***abcd","updatedAt":"2026-11-23T08:00:00Z"}
```

添加公钥请求：

```json
{"name":"工作机","publicKey":"ssh-ed25519 AAAAC3Nza... user@host"}
```

### 4.2 归档

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/archives` | 从工作流创建归档 |
| `GET` | `/api/archives` | 归档列表，支持 `?workflowId=`、`?q=`、`?page=`、`?size=` |
| `GET` | `/api/archives/{id}` | 归档详情（含快照） |
| `DELETE` | `/api/archives/{id}` | 删除归档（被计划引用时 409） |

列表接口做服务端分页与搜索：`page` 从 0 开始、`size` 默认 12（上限 100）、按 `createdAt` 降序；`q` 按名称和目标表模糊匹配（忽略大小写）。返回：

```json
{"items":[{"id":"<uuid>","name":"...","targetTable":"...","pointCount":2,
  "assertionCount":3,"workspaceFileCount":1,"createdAt":"..."}],
 "total":37,"page":0,"size":12,"totalPages":4}
```

`workflowId` 用于工作流详情页的归档计数（`size=100`）；回归页归档库走默认分页，配合搜索框和卡片/表格视图切换。

创建请求：

```json
{"workflowId":"<uuid>","name":"销售日报-20261123","description":"首次基线"}
```

创建前要求测试要点与断言均为最新 `APPROVED` 产物，断言 SQL 还必须通过只读安全检查，否则返回 `409`。归档快照包含批准的要点和断言全文，以及会话工作区内 UTF-8 的 `.sql`、`.csv`、`.tsv`、`.json`、`.jsonl`、`.txt` 文件全文和 SHA-256；最多 100 个文件、单文件 1 MiB、总量 10 MiB，超限时拒绝归档而不截断。测试数据请使用合成或脱敏内容。

### 4.3 回归

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/regression/plans` | 计划列表（含下次运行时间） |
| `POST` | `/api/regression/plans` | 新建计划 |
| `PATCH` | `/api/regression/plans/{id}` | 修改计划 |
| `DELETE` | `/api/regression/plans/{id}` | 删除计划及执行记录 |
| `POST` | `/api/regression/plans/{id}/run` | 手动触发 |
| `GET` | `/api/regression/plans/{id}/runs` | 计划执行历史 |
| `GET` | `/api/regression/runs?limit=50` | 全局最近执行 |
| `GET` | `/api/regression/runs/{id}` | 单次执行详情 |

计划请求：

```json
{"archiveId":"<uuid>","name":"每日回归","cronExpression":"0 0 2 * * *",
 "timezone":"Asia/Shanghai","enabled":true,
 "notificationChannel":"WEBHOOK","notificationTarget":"https://example.com/hook"}
```

`PATCH` 允许只传需要修改的字段（未传字段保持原值）。`cronExpression` 支持五段或六段，服务端统一为六段。

执行记录响应包含：

```json
{"status":"SUCCEEDED","mode":"DRY_RUN","triggerType":"MANUAL",
 "summary":{"total":2,"passed":2,"blocked":0,"highRisk":1,
   "items":[{"assertionId":"a1","verdict":"PASS","reason":"只读语句"}],
   "workspaceChanges":{"status":"CHECKED","changed":true,
     "added":["fixtures/new.csv"],"modified":["prepare.sql"],"deleted":[]}},
 "notificationStatus":"SKIPPED"}
```

执行前以归档 session 的当前工作区和快照哈希比较；新增、修改、删除的文件会标记在执行历史和详情中，但不会阻断后续断言扫描。旧版归档没有文件快照时标为 `BASELINE_NOT_CAPTURED`；检查异常标为 `CHECK_FAILED`，都不阻断执行。当前 `DRY_RUN` 仅做只读安全扫描，不连接数据库，因此不能代表真实测试数据验证通过。

## 5. 安全实现要点

- `SecretCipher` 使用 AES/GCM/NoPadding，随机 12 字节 IV，密文与 IV 分开 Base64 后以 `:` 连接。
- 模型 Token、Webhook/邮箱目标只存密文；返回 `keyHint` / `notificationTargetHint`。
- SSH 公钥解析后按 OpenSSH 规则生成 `SHA256:` 指纹；重复指纹返回 409。
- Webhook 发送前校验协议、主机和解析后的地址；默认拒绝 loopback/私有/链路本地地址。
- 所有查询带 `user_id`，跨用户访问返回 404。
- 审计动作：`credential.llm.save/delete`、`credential.ssh.add/delete`、`archive.create/delete`、`regression.plan.create/update/delete/run`。

## 6. 测试与验证

后端单元测试：

```powershell
cd backend
mvn test
```

覆盖点：

- `SecretCipherTest`：加解密往返、随机 IV、密文不含明文；
- `SqlSafetyCheckerTest`：只读语句通过，写操作、多语句、非 SELECT 被拦截；
- `WorkspaceSnapshotServiceTest`：测试文件快照、SHA-256、增删改识别、超限拒绝；
- `SshPublicKeyTest`：合法/非法公钥、指纹稳定；
- 现有工作流测试保持通过。

前端构建：

```powershell
cd frontend
npm run build
```

手工验收流程：

1. 使用管理员给定用户名和临时密码登录，首次登录修改密码后进入工作台；
2. 管理员重置密码或停用用户后，确认旧 Cookie 立即失效；
3. 确认账号 A 无法读取账号 B 的会话、测试场景、归档、回归计划和执行历史；
4. 凭证页保存模型 Token 与 SSH 公钥，刷新后仍显示脱敏信息，删除成功；
5. 智能测试中完成工作流两个阶段并确认，归档一份 `.sql` 与 `.csv` 测试文件；
6. 确认归档库显示测试数据文件数量，归档详情快照包含文件内容、哈希与断言；
7. 新建计划（可填 `0 */5 * * * *`），先不修改工作区并手动执行，确认文件检查无变更；
8. 修改/新增/删除归档中的工作区文件后再执行，确认历史显示变更文件列表，断言扫描仍完成且运行状态不因变更被阻断；
9. 沙箱执行、运营统计显示占位说明。

## 7. 已知限制

- 用户模型 Token 尚未接入真实 DSH 路由，只完成安全存储和状态展示。
- 归档前通过人工确认和只读安全检查；当前智能测试/回归尚未接入数据库执行器，不能将 dry-run 安全扫描说成真实测试通过。
- 工作区快照目前只纳入 UTF-8 文本 SQL/CSV/TSV/JSON/JSONL/TXT；二进制、大文件和其他格式不会被静默截断，超限会拒绝归档。
- 邮件通知未接入 SMTP，记录为 `NOT_CONFIGURED`。
- 定时调度按单实例设计；多实例部署需要数据库抢占或分布式锁。
- 删除计划会同时删除其执行历史，当前不提供软删除。

## 8. Docker 重建

Docker 镜像在构建时固化后端 jar 和前端静态资源，容器没有挂载源码。修改代码后执行 `docker compose restart` 或 `docker compose up -d` 只会复用旧镜像，不会更新页面或 API。

脚本位置：`docker/rebuild.bat`、`docker/rebuild.sh`。

Windows：

```powershell
cd docker
.\rebuild.bat                  # backend + llm-proxy + nginx
.\rebuild.bat frontend         # only the static UI
.\rebuild.bat backend          # only the API
.\rebuild.bat llm-proxy        # only the model proxy
.\rebuild.bat runtime          # only the DSH runtime image
.\rebuild.bat all --no-cache   # app images + DSH runtime, no cache
```

Linux / macOS：

```bash
cd docker
chmod +x rebuild.sh
./rebuild.sh
./rebuild.sh frontend
./rebuild.sh llm-proxy
./rebuild.sh runtime
./rebuild.sh all --no-cache
```

默认只构建 backend、llm-proxy、nginx；不重复构建耗时较长的 DSH runtime。只有改了 `runtime/` 时再执行 `rebuild.bat runtime` 或 `rebuild.bat all`。脚本校验 Compose 配置后构建镜像，并用 `up --no-build --pull never --force-recreate` 重建被选中的应用服务，不重启 PostgreSQL；默认不拉取 Docker Hub 基础镜像，可通过 `--pull` 显式更新基础镜像。之后检查健康接口和前端 HTTP 响应。构建失败时不会开始替换容器；健康检查失败会返回非零并输出相关日志。更新后浏览器使用 `Ctrl + F5` 强制刷新。

## 9. 开发态启动脚本

仓库根目录的 `start-dev.bat` 用于本地开发，不构建、不启动 Docker：

```powershell
cd G:\opencode\deepseek-platform

.\start-dev.bat                  # 自动选择端口并启动前后端
.\start-dev.bat --dry-run        # 只打印端口和命令
.\start-dev.bat --port 18080 --frontend-port 5173 --open
```

行为：

- 优先使用 `JAVA_HOME`、`MAVEN_HOME`、`NODE_HOME`，缺失时回退到 `G:\lijx\path_home` 便携工具链；
- 用真实绑定测试选择可用后端端口（优先 8080，其次 18080+），Vite 端口从 5173 起自动递增；
- 缺少 `node_modules` 时自动执行 `npm install`；
- 分别在两个窗口启动 `mvn spring-boot:run -Dspring-boot.run.profiles=dev` 和 `npm run dev`；
- 轮询 `/api/health`，可选 `--open` 自动打开浏览器；
- 关闭两个启动窗口即可停止服务。

本机 8080 可能被 Windows 保留但未监听，脚本会检测真实绑定失败并自动改选 18081 等端口。

## 10. OpenCode Go 适配

平台通过 `llm-proxy` 接收 DSH 的 Anthropic Messages 请求，再转发到 OpenCode Go 的 Anthropic 兼容入口：

```text
DSH container
  → http://llm-proxy:8081/anthropic/v1/messages
  → https://opencode.ai/inference/go/v1/messages
```

### 10.1 配置

编辑 `docker/.env`：

```text
LLM_API_KEY=sk-你的OpenCode-Go-Key
LLM_UPSTREAM=https://opencode.ai/inference/go
DSH_MODEL=deepseek-v4.1-flash
```

说明：

- `LLM_API_KEY` 是 OpenCode Go 控制台的 API Key；旧的 `DEEPSEEK_API_KEY` 仍作为回退，但新部署建议只用 `LLM_API_KEY`。
- `llm-proxy` 会同时发送 `x-api-key` 和 `Authorization: Bearer`，兼容 OpenCode Go 与旧 DeepSeek 网关。
- OpenCode Go 强制要求 `x-opencode-session`。代理会从平台代理令牌中取出会话 ID 自动注入；如果 DSH 已经发送该头，则保留 DSH 的值。
- 上游地址会拼接 DSH 请求的 `/v1/messages` 路径，因此 `LLM_UPSTREAM` 只写到 `/inference/go`。
- 模型使用 OpenCode Go 的裸 ID，例如 `deepseek-v4.1-flash`；旧的 `deepseek-flash` 会自动映射，`opencode-go/` 前缀会被去掉。

### 10.2 重建服务

本次适配涉及 `backend`、`llm-proxy` 和前端；若未修改 Runtime 源码，不必重建 DSH runtime：

```powershell
cd docker
docker compose build backend llm-proxy nginx
docker compose up -d --no-build --pull never --force-recreate backend llm-proxy nginx
```

或从仓库根目录运行 `docker\rebuild.bat`；默认重建 backend、llm-proxy 和 nginx。仅改前端可用 `docker\rebuild.bat frontend`；改了 Runtime 源码再用 `docker\rebuild.bat all`。

OpenCode Go 只解决模型调用；DSH 会话仍然需要本地构建 `dsh-runtime:0.2.2-rc.1`：

```powershell
cd G:\opencode\deepseek-platform
docker build -t dsh-runtime:0.2.2-rc.1 .\runtime
```

构建时使用 Dockerfile 配置的 Debian Aliyun mirror，降低 `deb.debian.org` 不可达造成的失败。运行时通过 `--patch /opt/dsh-platform/opencode-go.patch.yml` 应用兼容层，禁用 OpenCode Go 不接受的 DeepSeek 专属 `dsh_session_log` 和 `dsh_plugin_packages` 请求扩展；Session 数据仍由平台自己的数据库持久化。

### 10.3 验证

模型列表接口：

```powershell
curl.exe -sS https://opencode.ai/inference/go/v1/models
```

发送一条消息后检查：

```powershell
docker logs --tail=100 dsh-platform-llm-proxy-1
docker logs --tail=100 dsh-platform-backend-1
```

正常情况：

- `llm-proxy` 日志显示 `POST /anthropic/v1/messages -> 200`；
- 后端显示 `Starting harness container dsh-<session-id>`；
- 不再出现 `MissingSessionID`、`Invalid credential` 或镜像拉取错误。
- 真实 OpenCode Go 端到端请求已验证成功：DSH 使用隔离容器、平台代理令牌及会话头，经 llm-proxy 返回 HTTP 200，测试提示词得到回答 `OK`。

OpenCode Go 的真实联调已验证：模型 Key 的 `/usage` 接口返回 HTTP 200；经平台 `llm-proxy` 的真实 Messages 请求返回 HTTP 200，测试助手收到模型回复。对首次失败的原因也已确认是 DSH 专属 session-log 扩展字段，应用 runtime patch 后成功。

### 10.4 聊天区思考链与操作精简

本节按 [DeepSeek Harness `ui-chat` Turn Process Folding 设计](https://github.com/deepseek-ai/deepseek-harness/blob/master/packages/client/ui-chat/README.md#turn-process-folding) 对齐。当前 Docker runtime 配置为 `dsh-runtime:0.2.2-rc.1`，因此先实现该版本的 Normal / Compact 主行为，而非复制当前上游所有客户端插件功能。

右侧对话区会读取 DSH `assistant/message` 中的 `reasoning` / `thinking` 内容块：

- 对话按 `turn` 聚合，同一轮只有一个助手头像；保留轮次内部的 assistant message、tool call/result 顺序；
- 提供 DSH `Normal / Compact` 两种工作详情模式。Compact 是默认值，Normal 总是显示过程行，不显示整轮过程折叠条；
- 轮次执行期间，Compact 仍显示完整过程。只有已完成且存在最终回答的轮次才自动折叠；最终回答留在主对话区；
- 最新 step 只有在包含可见文本且不包含 tool-call 时才作为最终回答。此前思考、工具调用和中间 assistant 输出进入轮次过程区；无最终回答或以错误结束的轮次保留完整证据，不折叠；
- 折叠条汇总工具调用、中间回复/子代理数量和运行时长。展开后显示轮次过程；只读工具卡片自身仍可单独展开；
- 每条思考行默认收起，显示首行预览和字数，点击后查看完整推理文本；
- 标题显示思考文本字数，避免误以为没有输出；
- 如果模型没有返回推理块，需要设置推理强度，例如：
  ```text
  DSH_REASONING_EFFORT=high
  ```
  可选值取决于模型（如 `low`、`high`、`max`），留空则使用模型默认值。

右上角“工作详情”按钮切换 `Compact / Normal`，选择保存在浏览器 localStorage。模式只改变展示方式，不改写会话事件。
