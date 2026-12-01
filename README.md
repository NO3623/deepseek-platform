# DeepSeek 数据加工平台

把 DeepSeek Harness（DSH）封装成多用户、强隔离的 Web 智能体平台。

- 前端：Vue 3 + Vite + Element Plus + Vue Flow
- 后端：Spring Boot 3 / PostgreSQL / Flyway
- 运行时：每个活跃会话一个独立的 DSH 容器，通过 stdio JSON-RPC 2.0 驱动
- LLM 出口：统一平台 Key，由 `llm-proxy` 注入，Key 不进入用户容器

## 目录结构

```
backend/      Spring Boot API、会话/运行时编排、WebSocket
frontend/     Vue 三栏工作台 + 管理后台
llm-proxy/    Messages API 流式转发与平台 Key 注入
runtime/      DSH 会话容器镜像（node:24 + dsh sdk profile）
docker/       docker-compose 与 .env 模板
offline/      内网离线交付包：根目录为 amd64 产物，arm64/ 为 arm64 专用资源
docs/         DSH 协议调研与设计记录
```

内网（含 arm64）部署的镜像构建、导出与导入见
`docs/development/intranet-offline-deployment-guide.md`，arm64 包细节见 `offline/arm64/README.md`。

## 快速开始（生产 Docker）

### 一键启动（推荐）

需要先完成一次 `runtime` 镜像构建和 `docker/.env` 配置；之后可直接使用：

- **Windows**：双击 `start-platform.bat`，或在命令行执行：

  ```bat
  start-platform.bat
  ```

- **Linux / macOS**：

  ```bash
  ./start-platform.sh
  ```

脚本会依次完成：

1. 检查并启动 Docker（Windows 会自动拉起 Docker Desktop）。
2. 当 `LLM_UPSTREAM` 指向本机 mock 时，自动启动 `scripts/mock-llm.js`（9099）。
3. 执行 `docker compose --env-file .env up -d`。
4. 轮询 `/api/health`，必要时重启 nginx 恢复主机端口转发。
5. 输出工作台、管理后台地址和容器状态。

可选参数：

```bat
start-platform.bat --build      REM 启动前重建镜像
start-platform.bat --no-pause   REM 脚本调用时不暂停
```

```bash
./start-platform.sh --build
```

日志位于 `logs/mock-llm.log`、`logs/mock-llm.err.log`。

### 手动启动

1. 构建会话运行时镜像：

   ```bash
   docker build -t dsh-runtime:0.2.2-rc.1 ./runtime
   ```

2. 准备配置：

   ```bash
   cd docker
   cp .env.example .env
   # 修改 DB_PASSWORD / PLATFORM_ADMIN_TOKEN / PROXY_SIGNING_SECRET / DEEPSEEK_API_KEY
   ```

3. 启动：

   ```bash
   docker compose up -d --build
   ```

4. 打开 `http://<host>/admin`，输入 `PLATFORM_ADMIN_TOKEN`，创建用户并安全交付一次性临时密码。
   用户打开 `http://<host>/login` 使用用户名和临时密码登录，首次登录会被要求修改密码。

### Windows：Docker Desktop + WSL2

1. 以管理员 PowerShell 启用 WSL2 与虚拟机平台，然后重启：

   ```powershell
   dism /online /enable-feature /featurename:Microsoft-Windows-Subsystem-Linux /all /norestart
   dism /online /enable-feature /featurename:VirtualMachinePlatform /all /norestart
   ```

2. 更新 WSL 并设为默认版本 2：

   ```powershell
   wsl --update
   wsl --set-default-version 2
   ```

3. 安装并启动 Docker Desktop（使用 WSL2 后端），确认 Linux 引擎可用：

   ```powershell
   docker version --format '{{.Server.Os}} {{.Server.Version}}'
   docker run --rm hello-world
   ```

   预期输出 `linux 29.x`。

4. 国内网络拉取镜像超时时，在 `%USERPROFILE%\.docker\daemon.json` 增加镜像加速，
   然后 `docker desktop restart`：

   ```json
   {
     "registry-mirrors": [
       "https://docker.m.daocloud.io",
       "https://docker.1ms.run"
     ]
   }
   ```

   部分加速器对镜像有白名单限制，拉取 `postgres:16-alpine` 或
   `tecnativa/docker-socket-proxy:0.2` 可能报 `this image is not in the allowlist`。
   此时可显式从可用源拉取后重命名到 compose 期望的标签：

   ```bash
   docker pull docker.1ms.run/library/postgres:16-alpine
   docker tag  docker.1ms.run/library/postgres:16-alpine postgres:16-alpine
   docker pull docker.1ms.run/tecnativa/docker-socket-proxy:0.2
   docker tag  docker.1ms.run/tecnativa/docker-socket-proxy:0.2 tecnativa/docker-socket-proxy:0.2
   ```

5. Windows 休眠/唤醒后若 `http://localhost:8088` 出现连接被重置或 502，而容器内部
   `wget http://backend:8080/api/health` 正常，通常是 Docker Desktop 的主机端口转发失效，
   执行 `docker restart dsh-platform-nginx-1` 即可恢复。

### 真实 DSH 运行时的冒烟验证

会话容器使用只读根文件系统、非 root 用户与每会话独立挂载，因此镜像中有两处必要修正：
`NARB_DISABLE_NATIVE_CACHE=1`（否则原生模块缓存无法写入只读根），以及首次初始化时删除
构建期模板里的 `.credentials.yaml` / `.anonymous-user-id`（DSH 会按会话重新生成，mode 600）。

命名卷的 `volume-subpath` 挂载需要支持该选项的 Docker Engine（本机 Docker 29.7.2 验证通过；
Linux 生产环境请先确认 `docker run --mount ...,volume-subpath=...` 可用）。`docker` 运行时
必须配置 `platform.runtime.llm-base-url` 指向 `llm-proxy`，否则平台会拒绝启动会话容器，
以避免真实平台 Key 被传入用户容器。

完整的真实链路验证按上面的 compose 启动即可：创建用户并发送消息后，后端会为该活跃会话启动
一个 `dsh-runtime` 容器，容器通过 `dsh-internal` 网络访问 `llm-proxy`，事件经 WebSocket
回流到工作台。停止任务会终止并删除会话容器。

Windows 主机可直接运行仓库内的 E2E 脚本（需主机可执行 `docker inspect/exec`）：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\e2e-stack.ps1 `
  -BaseUrl http://localhost:8088 -AdminToken <PLATFORM_ADMIN_TOKEN>
```

脚本覆盖双用户创建、入口 Cookie、WebSocket、真实 DSH 审批（`allowed-once`）、工具调用、
turn/end、事件回放、跨用户 404、会话停止清理、令牌撤销 401，以及会话容器只看到自身目录
（`volume-subpath`）的隔离检查。

没有真实 Key 时可先用 mock LLM 验证整条链路：

```bash
node scripts/mock-llm.js          # 主机 :9099
```

并把 `docker/.env` 的 `LLM_UPSTREAM` 改为 `http://host.docker.internal:9099`（Linux 主机需让
`llm-proxy` 能解析 `host.docker.internal`，或改为主机 IP），然后重启 `llm-proxy`。

## 本地开发

### 零依赖演示（H2 + mock）

不需要 PostgreSQL 或 Docker，可直接体验完整三栏工作台与管理后台：

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

`dev` profile 使用 H2 文件库（`backend/data-dev/db`、PostgreSQL 兼容模式）、关闭 Flyway
并自动建表，运行时为 `mock`，管理令牌默认 `dev-admin-token`。

```bash
cd frontend
npm install
npm run dev     # http://localhost:5173，/api 与 /ws 代理到 8080
```

打开 `http://localhost:5173/admin`，输入 `dev-admin-token` 创建用户并安全交付临时密码；
然后在 `http://localhost:5173/login` 登录并设置个人密码。

### 本地 llm-proxy（验证 Key 轮换/转发）

```bash
cd llm-proxy
mvn -DskipTests package
PLATFORM_ADMIN_TOKEN=dev-admin-token \
PROXY_SIGNING_SECRET=dev-proxy-secret \
DEEPSEEK_API_KEY=sk-your-key \
java -jar target/dsh-llm-proxy-0.1.0-SNAPSHOT.jar   # :8081
```

`dev` profile 已把 `platform.proxy.admin-url` 指向 `http://localhost:8081`，
管理后台“平台 Key”页签即可读取状态并轮换 Key（Key 只保存在代理进程内存中）。

### 使用 PostgreSQL

```bash
# 任一方式启动 PG，例如：
docker run -d --name dsh-pg -p 5432:5432 \
  -e POSTGRES_DB=dsh_platform -e POSTGRES_USER=dsh -e POSTGRES_PASSWORD=dsh postgres:16-alpine

cd backend
mvn spring-boot:run \
  -Dspring-boot.run.arguments="--platform.runtime.mode=mock"
```

`platform.runtime.mode` 支持三种取值：

| 模式 | 用途 | 说明 |
|---|---|---|
| `docker` | 生产 | 每会话一个锁定容器的 DSH 进程 |
| `local` | 开发 | 直接启动本机 Node 24 + dsh，需 `PLATFORM_LOCAL_DSH` 指向 dsh bin |
| `mock` | 演示 | 内置模拟 Agent，用于无 Docker 时验证界面 |

## 多用户与账号安全

- 管理员创建唯一用户名和一次性临时密码；用户首登必须改密。密码以 PBKDF2-HMAC-SHA256 加盐哈希保存。
- 用户登录后服务端设置 30 天 HttpOnly session Cookie；session token 只保存在 HttpOnly Cookie，不通过访问链接、URL 查询参数或 `X-Platform-Token` 对用户开放。
- 历史 `/u/<token>` 登录入口已停用，V7 迁移会撤销原有 bearer links 和旧 Cookie；已有用户数据保留，管理员需为旧用户设置用户名并发放临时密码。
- 管理员可重置密码或停用用户；这两种操作都会撤销该用户现有的登录 session。
- `/admin` 管理后台仍由独立 `PLATFORM_ADMIN_TOKEN` 保护，请使用强随机值、通过安全管理渠道保存，切勿复用用户密码。
- 每个用户独立的库目录、DSH home 与会话工作区：`/data/users/<userId>/...`。
- 会话容器以 `--read-only --user 1000:1000 --cap-drop ALL --security-opt no-new-privileges`
  启动，只挂载**本会话自己的目录**（命名卷通过 `volume-subpath`，本地开发用 bind mount）
  到 `/data/users/<userId>/sessions/<sessionId>`，另加 `/tmp` tmpfs，并限制内存/CPU/pids。
  容器内看不到其他用户或其他会话的目录；测试停止后容器即被删除。
- 会话容器只加入内部网络 `dsh-internal`，通过服务名访问 `llm-proxy`，不暴露到宿主机。
- 容器拿到的 `DEEPSEEK_API_KEY` 是 `pk_` 前缀的短期 HMAC 令牌，`llm-proxy` 校验后
  替换为真实平台 Key；真实 Key 从不下发到用户容器。
- 管理端使用独立的 `X-Admin-Token`，不复用用户令牌。

## 会话、工作区与 SQL 流转图

界面按三栏组织：

- **左栏**：文件库与当前会话工作区（搜索、查看、加入工作区、移除）。文件查看使用 CodeMirror 只读展示，SQL 自动高亮。
- **中栏**：当前工作区内 `.sql` 作业的数据加工流转图。
- **右栏**：统一聊天区；顶部提供会话历史弹层与新建会话，消息流与一体化输入框连续排布，不再使用 tab 切换。

顶部提供应用名、场景选择：

- 应用：`F-AMA`、`F-CACA`、`F-CMB`，可在 `frontend/src/config.js` 中扩展。
- 场景：`开发自测` 联动显示 GIT 库名与分支名；`集成测试` 联动显示环境名。
- 选择结果保存在浏览器 localStorage，刷新后恢复。

工作区与“会话”一一对应，通过右栏“会话历史”切换。

左右栏支持拖动分隔条水平调整宽度；分隔条上的圆形按钮可收起/展开对应栏，宽度与折叠状态保存在浏览器 localStorage。中间流转图会在区域尺寸变化后自动适配。

界面配色参考 [deepseek.com](https://www.deepseek.com/en/)：`#f9f8f8` 米白背景、白色卡片、`#4d6bfe` 品牌蓝、`#152443` 深蓝标题、`#202124` 正文，浅色 CodeMirror 预览与浅色流程图。

中间流转图由 `GET /api/sessions/{id}/sql-flow` 生成。后端只读取本会话工作区
（最多 4 层目录、60 个 `.sql` 文件、单文件 512 KB），剥离注释和字符串字面量后，
用轻量规则提取表依赖：

- 输入表：`FROM` / `JOIN`
- 输出表：`INSERT INTO|OVERWRITE TABLE`、`CREATE TABLE`、`MERGE INTO`、`UPDATE`、`DELETE FROM`

表节点与 SQL 作业节点构成二分图，前端用 Vue Flow 渲染为纵向 DAG。流转图默认只展示 SQL 作业节点，作业之间按共享表推导依赖；点击作业节点底部：

- **加工关系**：展开该作业的输入表、产出表和连线，可返回作业视图。
- **思考过程**：在右侧抽屉展示该作业的静态分析步骤与表关系。

“思考过程”来自 SQL 静态解析，不是 Agent 的实时推理。该解析器
不执行 SQL，也不是完整语法分析；CTE、子查询中的常见写法可以识别，复杂方言
可能需要补充规则。

### 执行历史

只要当前工作区包含 `.sql` 文件，每次发送分析请求都会记录一条执行快照，包含：

- 开始执行时间与提示词
- 当时的工作区文件列表
- 当时的 SQL DAG
- 本轮对话结束时的会话事件位置

中间栏“数据加工流转”旁的“执行历史”下拉展示最近 50 条记录。选中某条记录后：

- 左侧自动切到“工作区”，显示该次执行的文件快照
- 右侧对话回放到该次执行结束时的消息
- 中间 DAG 切换为该次执行的快照
- 输入框进入只读状态，点击“返回当前”恢复实时工作区和对话

快照持久化在 `analysis_runs` 表，由 Flyway `V2__analysis_runs.sql` 创建。

后端只持久化 DSH 的 `session.event` 事件并广播，不做聊天投影。前端
`projector.js` 用于实时渲染和历史回放，刷新/重连后聊天记录保持一致。

## 已知限制

- SQL 流转图基于轻量正则解析，不是数据库级 lineage 引擎。
- DSH 为预发布版本（`0.2.2-rc.1`），协议差异集中在 `backend/runtime` 层。
- 聊天为整段打字机效果，不是逐 token 流式。
- “停止任务”通过终止会话容器实现，下次发消息时自动 `session/resume`。
