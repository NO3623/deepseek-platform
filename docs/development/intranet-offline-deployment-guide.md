# 内网离线部署与调试指南

本文面向目标内网没有 Maven、npm 或 Docker Hub 仓库访问权限，但允许安装 Docker Engine / Compose 并导入镜像的场景。推荐采用“联网构建机制作完整镜像包 → 通过批准的介质传入内网 → 内网 Docker 本地运行”的方式；目标机不编译代码、不安装 Maven/npm，也不需要访问 Docker Hub。

## 1. 部署模式与边界

推荐先用 `mock` 模式验证门户、会话和工作流 UI，再切换到 `docker` 模式验证真实 DSH 与模型服务：

| 模式 | `PLATFORM_RUNTIME_MODE` | 用途 | 依赖 |
|---|---|---|---|
| Mock 调试 | `mock` | 内网基础连通性、UI、会话与工作流验收 | 应用镜像、PostgreSQL；不需要 DSH runtime 镜像或模型 Key |
| DSH 联调 | `docker` | 验证隔离容器、代理和真实模型调用 | 另需 DSH runtime 镜像；模型上游必须能从内网访问 |

“离线”仅表示构建和部署不访问公共软件仓库。若网络完全隔离，`docker` 模式仍需一个内网可达、兼容 Anthropic Messages API 的模型网关；否则请使用 `mock` 模式做界面和平台流程调试。OpenCode Go 公网端点在无外网的网络中不可用。

目标机仍须有 Docker Engine、Docker Compose V2 和可用的 Linux 容器运行环境。若这些也未安装，需要先从内网软件源或经批准的离线安装包安装；本指南不通过 Docker Hub 安装 Docker。

## 2. 推荐拓扑

```text
浏览器
  └─ HTTP_PORT (仅开放此入口)
       └─ nginx/frontend
            └─ backend ── PostgreSQL
                 ├─ llm-proxy ── 内网模型网关 / OpenCode Go
                 └─ socket-proxy ── Docker Engine ── 每会话 DSH 容器
```

- Compose 中 PostgreSQL、backend、llm-proxy 和 Docker socket proxy 不直接发布宿主机端口；默认只发布 nginx 的 `HTTP_PORT`。
- backend 通过受限 socket proxy 管理 DSH 容器，不要将 Docker socket proxy 或 Docker API 暴露给办公网。
- `dsh-internal` 是隔离网络；模型凭证只放在 `llm-proxy` 配置，不要放进 DSH 容器或镜像。
- 生产/共享调试环境建议放在 Linux 主机，并限制 HTTP 入口来源；跨网段使用内网反向代理和 TLS。

## 3. 生成离线镜像包（联网构建机）

### 3.1 准备

1. 取与目标部署一致的项目 commit。联网构建机的 Docker Engine 架构应与目标机一致（例如都为 `linux/amd64`）。
2. 构建机安装 Docker Engine 和 Compose V2，并能访问 Docker Hub、Dockerfile 中配置的 Debian/Aliyun 与 npm 镜像源。
3. 只在构建机临时准备 Compose 需要的 `.env`。从模板复制即可；构建过程不需要真实模型 Key：

```bash
cd deepseek-platform
cp docker/.env.example docker/.env
```

`.env` 是本地敏感配置，不要复制进离线包、源代码包或镜像层。

### 3.2 构建最终运行镜像

在项目根目录执行：

```bash
docker pull postgres:16-alpine
docker pull tecnativa/docker-socket-proxy:0.2

docker build -t dsh-runtime:0.2.2-rc.1 ./runtime
cd docker
docker compose build --pull backend llm-proxy nginx
cd ..
```

Runtime 镜像需单独构建，因为平台会按需用它启动每个 DSH 会话容器。构建阶段可能下载 Maven 依赖、npm 包、OS 包和基础镜像；这些下载只发生在联网构建机，不发生在内网目标机。

确认本地镜像齐全（Compose 项目名由配置固定为 `dsh-platform`）：

```bash
docker image inspect \
  dsh-runtime:0.2.2-rc.1 \
  dsh-platform-backend:latest \
  dsh-platform-llm-proxy:latest \
  dsh-platform-nginx:latest \
  postgres:16-alpine \
  tecnativa/docker-socket-proxy:0.2
```

若 `docker image inspect` 显示的应用镜像标签与上面不同，先用 `docker compose images` 检查实际标签，并在导出、导入和 Compose 配置中保持一致。不要在离线机上运行 `docker compose build`。

### 3.3 导出镜像与版本清单

```bash
mkdir -p release/images
docker save -o release/images/dsh-platform-images.tar \
  dsh-runtime:0.2.2-rc.1 \
  dsh-platform-backend:latest \
  dsh-platform-llm-proxy:latest \
  dsh-platform-nginx:latest \
  postgres:16-alpine \
  tecnativa/docker-socket-proxy:0.2
```

将本 commit 的项目文件和镜像 tar 一起打包；排除 `docker/.env`、`data/`、`data-dev/`、`logs/`、`frontend/node_modules/` 和各模块 `target/`。生成校验值并随包传递：

```bash
sha256sum release/images/dsh-platform-images.tar > release/SHA256SUMS
```

Windows 构建机可用：

```powershell
Get-FileHash .\release\images\dsh-platform-images.tar -Algorithm SHA256
```

经批准的文件传输介质应同时运送：镜像 tar、校验值、对应版本的 Compose 文件/项目文件和本指南。不要运送构建机的 `.env`、模型 Key、访问链接或数据库数据。

## 4. 内网目标机部署

### 4.1 导入与校验

```bash
sha256sum -c release/SHA256SUMS
docker load -i release/images/dsh-platform-images.tar

docker image inspect \
  dsh-runtime:0.2.2-rc.1 \
  dsh-platform-backend:latest \
  dsh-platform-llm-proxy:latest \
  dsh-platform-nginx:latest \
  postgres:16-alpine \
  tecnativa/docker-socket-proxy:0.2
```

将同一 commit 的项目目录放到目标机，之后所有 Compose 命令均从 `docker/` 目录执行。不要混用不同 commit 的 Compose 文件和镜像。

### 4.2 设置目标机配置

```bash
cd deepseek-platform/docker
cp .env.example .env
```

编辑 `.env`，至少设置以下变量：

```dotenv
DB_PASSWORD=<独立随机值>
PLATFORM_ADMIN_TOKEN=<独立随机值>
PROXY_SIGNING_SECRET=<独立随机值>
PLATFORM_CREDENTIAL_KEY=<稳定且备份的独立随机值>
PLATFORM_RUNTIME_MODE=mock
HTTP_PORT=8080
```

可在可信环境使用 `openssl rand -hex 32` 生成随机值，禁止沿用模板中的 `change-me-*`。`PLATFORM_CREDENTIAL_KEY` 用于加密用户凭证和通知目标；必须安全备份，变更后既有密文将无法解密。`docker/.env` 已被 Git 忽略，权限应限制为部署账户可读。

先做不依赖外部模型的 UI/平台验收时，使用 `PLATFORM_RUNTIME_MODE=mock`，并将 `LLM_API_KEY` 留空即可。

需要真实 DSH 联调时，再切换为：

```dotenv
PLATFORM_RUNTIME_MODE=docker
DSH_RUNTIME_IMAGE=dsh-runtime:0.2.2-rc.1
LLM_API_KEY=<由密钥管理流程注入>
LLM_UPSTREAM=<内网兼容网关地址，或经批准的公网端点>
DSH_MODEL=<网关支持的模型 ID>
```

不要把真实 Key 写进 Compose 文件、Dockerfile、Git、离线镜像包或问题日志。若内网模型网关使用企业 CA，应将 CA 正确加入代理容器的 Java 信任库；不要通过关闭 TLS 校验绕过证书错误。

### 4.3 启动（禁止构建和拉取）

使用当前 Compose V2：

```bash
docker compose up -d --no-build --pull never
docker compose ps
docker compose images
```

`--no-build --pull never` 确保目标机只使用已导入的镜像，不调用 Maven/npm，也不访问 Docker Hub。若镜像缺失，启动应失败并回到镜像包检查，不要临时改成自动拉取。

### 4.4 验收

```bash
curl -fsS http://localhost:8080/api/health
docker compose logs --tail=100 backend
docker compose logs --tail=100 nginx
```

通过浏览器打开 `http://<内网主机名或IP>:8080/`。管理后台为 `/admin`，管理员认证使用 `.env` 中的 `PLATFORM_ADMIN_TOKEN`。在管理后台创建用户，安全交付一次性临时密码；用户前往 `/login` 使用用户名和临时密码登录，首次登录必须修改密码。平台不再用可转发的 `/u/<token>` 作为用户登录入口。

Mock 模式下创建会话并发送一条短消息，确认 UI、事件流和工作流页面正常。完成后若要联调真实模型，按 4.2 节改为 `docker` 模式并重建 backend 容器：

```bash
docker compose up -d --no-build --pull never backend
```

真实联调需要确认 `llm-proxy` 容器可以访问配置的模型上游。观察 `docker compose logs -f llm-proxy backend`；成功请求应有代理 2xx 响应，且会话能收到 assistant 回复。

## 5. 更新、回滚与数据保护

- 每次交付使用新的 release 目录，记录 Git commit、镜像标签和 SHA-256；回滚时重新 `docker load` 上一版镜像包，再用对应版本的 Compose 文件启动。
- 应用启动会执行 Flyway 数据库迁移。升级前先停写并备份 PostgreSQL 和 `platform-data`，确认回滚版本兼容迁移后的 schema；不要把“切回旧镜像”视为数据库回滚。
- PostgreSQL 数据保存在 `pgdata` 卷，用户文件和会话工作区保存在 `platform-data` 卷。两者都应纳入备份策略。
- 备份加密密钥 `PLATFORM_CREDENTIAL_KEY` 与数据库备份应分开保管但同时可恢复。失去密钥会导致已保存的加密凭证不可用。
- 删除容器时不要执行 `docker compose down -v`，该命令会删除持久数据卷。
- 限制目标机宿主端口、防火墙来源和管理员令牌访问；只将 nginx 暴露给内网用户。

## 6. 无联网构建机时的次选方案

如果代码不能送到联网构建机，应在受控网络边界预先准备与目标 Linux 架构一致的离线构建材料，再在内网构建：

- Maven：为 backend 和 llm-proxy 分别预填 Maven 本地仓库，执行完整离线 `mvn -o ... package` 验证；仅运行 `dependency:go-offline` 不保证所有构建插件均已缓存。
- npm：在与目标镜像一致的 Linux/Node 版本下预填 npm cache，并用锁文件执行离线安装和生产构建。当前 Dockerfile 为规避 Windows 锁文件中的平台可选依赖问题，会在 Linux 镜像内重新解析依赖，因此需提供兼容的 Linux 缓存或调整构建输入。
- Docker：导入所有 Dockerfile `FROM` 使用的基础镜像；Runtime 构建还需要 Node 24 Debian 基础镜像、apt 包和 DSH/pnpm npm 包。只导入最终应用的基础镜像不够完成 Runtime 构建。
- 更稳妥的做法仍是把源代码交给获准的 Linux 构建机产出最终运行镜像，再以 `docker save/load` 传入内网。

目标机可以没有 Maven、npm、Docker Hub 访问；但若没有 Docker Engine，或既无可用运行镜像包、又无离线构建依赖材料，则无法仅凭源代码完成容器部署。
