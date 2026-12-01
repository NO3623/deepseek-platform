# 内网离线部署与调试指南

本文面向目标内网没有 Maven、npm 或 Docker Hub 仓库访问权限，但允许安装 Docker Engine / Compose 并导入镜像的场景。推荐采用“联网构建机制作完整镜像包 → 通过批准的介质传入内网 → 内网 Docker 本地运行”的方式；目标机不编译代码、不安装 Maven/npm，也不需要访问 Docker Hub。

## 1. 部署模式与边界

推荐先确认部署链路（镜像、数据库、容器启动）可用，再用 `docker` 模式完成真实功能验收：

| 模式 | `PLATFORM_RUNTIME_MODE` | 用途 | 依赖 |
|---|---|---|---|
| Mock 调试 | `mock` | 内网基础连通性、UI、会话与工作流验收 | 应用镜像、PostgreSQL；不需要 DSH runtime 镜像或模型 Key |
| DSH 联调 | `docker` | 验证隔离容器、代理和真实模型调用 | 另需 DSH runtime 镜像；模型上游必须能从内网访问 |

**`mock` 和 `docker` 不是同一套行为，不能互相替代验收**：`mock` 不启动 DSH 进程、不调用模型，助手回复是内置样例，工作流产物是固定样板，也不会真正读写会话工作区；两套模式的数据（用户、会话、归档）也分属各自的数据库。因此“mock 下页面能用”不代表 `docker` 模式可用，正式交付一律以 `docker` 模式验收。

“离线”仅表示构建和部署不访问公共软件仓库。若网络完全隔离，`docker` 模式仍需一个内网可达、兼容 Anthropic Messages API 的模型网关；否则请使用 `mock` 模式做界面和平台流程调试。OpenCode Go 公网端点在无外网的网络中不可用。

目标机仍须有 Docker Engine、Docker Compose V2 和可用的 Linux 容器运行环境。若这些也未安装，需要先从内网软件源或经批准的离线安装包安装；本指南不通过 Docker Hub 安装 Docker。

**镜像架构必须与目标机一致。** 镜像与指令集绑定，`linux/amd64` 归档在 arm64 机器上会以 `exec format error` 失败，反过来也一样；两者标签完全相同，最容易在“混导”时出错。amd64 目标机按第 3–5 节手工流程处理；arm64（鲲鹏、飞腾等）目标机使用独立的 `offline/arm64/` 交付目录，流程见第 7 节。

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
- 生产/共享调试环境建议放在 Linux 主机，并限制 HTTP 入口来源。
- 用户登录改为提交用户名和密码后，HTTPS 不再是可选项：除本机调试外，应经内网反向代理启用 TLS，避免口令在明文 HTTP 上传输。

## 3. 生成离线镜像包（联网构建机）

### 3.1 准备

1. 取与目标部署一致的项目 commit。镜像架构必须与目标机一致：目标是 amd64 时在本节按 `linux/amd64` 直接构建；目标是 arm64 时不要照搬本节命令，改用 `offline/arm64/build/build-arm64-images.sh`（buildx `--platform linux/arm64`，见第 7 节）。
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

经批准的文件传输介质应同时运送：镜像 tar、校验值、对应版本的 Compose 文件/项目文件和本指南。不要运送构建机的 `.env`、模型 Key、管理员令牌或数据库数据。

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

导入后逐个确认架构与目标机一致（否则要到创建会话时才报 `exec format error`）：

```bash
docker image inspect dsh-runtime:0.2.2-rc.1 --format '{{.Os}}/{{.Architecture}}'
# amd64 目标机期望 linux/amd64；arm64 目标机期望 linux/arm64
```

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
PLATFORM_RUNTIME_MODE=docker
HTTP_PORT=8080
```

可在可信环境使用 `openssl rand -hex 32` 生成随机值，禁止沿用模板中的 `change-me-*`。`PLATFORM_CREDENTIAL_KEY` 用于加密用户凭证和通知目标；必须安全备份，变更后既有密文将无法解密。`docker/.env` 已被 Git 忽略，权限应限制为部署账户可读。

先做不依赖外部模型的连通性验证时，可临时使用 `PLATFORM_RUNTIME_MODE=mock`，并将 `LLM_API_KEY` 留空；但 mock 只用于验证部署链路本身（见第 1 节的边界说明），正式交付必须切回 `docker`。

`PLATFORM_BACKEND_URL` 由 Compose 固定为 `http://backend:8080`，供 llm-proxy 上报按用户 Token 用量，不要改成对外地址；llm-proxy 与 backend 使用同一个 `PLATFORM_ADMIN_TOKEN`，用量上报才不会被 403 拒绝。

真实模型调用还需要补充以下几项（`PLATFORM_RUNTIME_MODE` 保持 `docker`）：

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

首次登录后应确认两件事：工作台能加载会话列表；管理后台「用户与账号」里该用户的「首次登录需改密」标记已消失。管理员还可点击用户查看近 30 天 / 近 180 天的 Token 用量趋势——该数据来自 llm-proxy 对上游 `usage` 字段的上报，切换 `docker` 模式并产生真实调用后才会出现，历史请求不会回溯补算。

Mock 模式下可创建会话并发送一条短消息，用来确认事件流、WebSocket 和页面渲染正常；但这只验证链路，不代表模型可用。若之前用 mock 启动过，切回 `docker` 模式后需要重建 backend 容器使其加载新配置：

```bash
docker compose up -d --no-build --pull never backend
```

真实联调需要确认 `llm-proxy` 容器可以访问配置的模型上游。观察 `docker compose logs -f llm-proxy backend`；成功请求应有代理 2xx 响应，且会话能收到 assistant 回复。

## 5. 更新、回滚与数据保护

- 每次交付使用新的 release 目录，记录 Git commit、镜像标签和 SHA-256；回滚时重新 `docker load` 上一版镜像包，再用对应版本的 Compose 文件启动。
- **从旧版本升级（含账号认证的版本）**：`V7` 迁移会撤销所有 `/u/<token>` 访问链接，并让既有用户处于「无用户名 + 首次登录需改密」状态。升级后必须立刻由管理员在 `/admin` 逐个「设置账号」，生成用户名和临时密码，否则用户会一直停在登录页无法进入。用户的历史会话、工作流、归档和回归记录仍绑定原用户，不会丢失。
- **升级到含用量统计的版本后**，Token 趋势从升级时刻开始累积；升级前的调用无法补算。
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

## 7. ARM64（aarch64）目标机

arm64 目标机（鲲鹏、飞腾、Ampere 等）不能使用第 3–5 节产出的 amd64 归档：镜像与指令集绑定，且两者的镜像标签完全相同，混放混导后表现为启动失败或创建会话时报 `exec format error`。arm64 的构建、导出、自查、启动脚本与配置模板集中放在 **`offline/arm64/`**，与 `offline/` 下已有的 amd64 包（`images/`、`deploy/`、`build/`）互不共享文件；细节见 `offline/arm64/README.md`。

### 7.1 与 amd64 流程的差异

| 环节 | amd64 | arm64 |
|---|---|---|
| 构建 | `docker compose build`，原生执行 | buildx `--platform linux/arm64 --load`，x86 构建机需 QEMU 模拟 |
| 镜像清单 | 第 3.3 节的手工 `docker save` 命令 | `offline/arm64/build/images.txt`（唯一来源） |
| 归档 | `offline/images/dsh-platform-images.tar` | `offline/arm64/images/dsh-platform-images-arm64.tar` |
| 部署文件 | `docker/` 或 `offline/deploy/` | `offline/arm64/deploy/docker-compose.yml`（每服务 `platform: linux/arm64`） |
| 旧引擎兼容 | 未提供 | `docker-compose.bindmount.yml`（无 `volume-subpath` 时用） |
| 前置/导入/启动 | 手工命令 | `check-env.sh` / `import-images.sh` / `start.sh` |

### 7.2 构建（联网构建机）

优先使用真实 arm64 Linux 构建机（原生构建）；只有 amd64 机器或 Windows + Docker Desktop 时用交叉构建。交叉构建时 `mvn`、`npm` 和 `dsh --profile sdk` 初始化都在 QEMU 下执行，耗时约为原生的 3–10 倍，且对内存敏感（Docker Desktop 建议 ≥ 8 GB）。

```bash
# Linux：x86 构建机先装一次 binfmt（arm64 构建机跳过）
docker run --privileged --rm tonistiigi/binfmt --install arm64

cd offline/arm64/build
sh build-arm64-images.sh            # 构建 4 个应用镜像 + 拉取 2 个基础镜像
sh build-arm64-images.sh backend    # 只重建指定上下文
```

Windows 构建机：

```powershell
cd <项目>\offline\arm64\build
powershell -ExecutionPolicy Bypass -File .\build-arm64-images.ps1 -Only backend,nginx
```

脚本会创建并使用独立的 buildx 构建器，最后逐个断言 `Architecture` 为 `linux/arm64`，不通过即非 0 退出。注意：脚本会把构建机上同名 tag（如 `postgres:16-alpine`）覆盖为 arm64 版本，若该机同时运行 amd64 版平台，构建后需重新拉取 amd64 基础镜像。

### 7.3 导出与校验

```bash
cd offline/arm64/build
sh export-arm64-bundle.sh
```

产出 `images/dsh-platform-images-arm64.tar`、`SHA256SUMS`、`MANIFEST.txt`（commit、构建时间、每个镜像的 ID/架构/大小/构建时间）。**将整个 `offline/arm64/` 目录**拷入内网（如 `/opt/dsh-arm64`），不要把 amd64 与 arm64 归档放在同一目录。

### 7.4 目标机自查、导入与启动

```bash
cd /opt/dsh-arm64/deploy
sh check-env.sh --no-image     # 架构/引擎/Compose/socket/内存/磁盘/volume-subpath 能力
sh import-images.sh            # SHA-256 校验 → docker load → 逐镜像核对 arm64
cp env.example .env && chmod 600 .env
# 修改 DB_PASSWORD / PLATFORM_ADMIN_TOKEN / PROXY_SIGNING_SECRET / PLATFORM_CREDENTIAL_KEY
sh check-env.sh                # 再查一次（此时包含镜像与 .env）
sh start.sh                    # up -d --no-build --pull never + 健康检查
```

`.env` 变量与第 4.2 节一致；`start.sh` 会拒绝仍含 `change-me-*` 的配置，并在启动前确认 `DSH_RUNTIME_IMAGE` 已导入。接口与后台验收同第 4.4 节。

### 7.5 旧引擎：没有 `volume-subpath` 时

默认方案用命名卷 `dsh-platform_platform-data` + `volume-subpath` 只挂载“本会话自己的目录”，这是会话间隔离的基础。若 `check-env.sh` 报 Docker Engine 不支持该挂载选项：

1. 优先升级 Docker Engine；或
2. 改用宿主机目录 bind mount（隔离性不变，仍是每会话只挂自己那一个目录）：

```bash
echo 'PLATFORM_DATA_ROOT=/opt/dsh-platform/data' >> .env
sudo mkdir -p /opt/dsh-platform/data && sudo chown -R 1000:1000 /opt/dsh-platform/data
sh check-env.sh --bind
sh start.sh --bind
```

两种方案的数据位置不同，切换前需停容器并迁移数据（命令见 `offline/arm64/README.md` 第 6 节），不要用 `down -v` 清理。

### 7.6 arm64 常见问题

| 现象 | 处理 |
|---|---|
| `exec format error`，容器秒退 | 导入了 amd64 镜像；`docker image inspect <tag> --format '{{.Architecture}}'` 应为 `arm64`，删除后重新导入 |
| 交叉构建在依赖安装/`dsh` 初始化阶段被 Killed | 构建内存不足，提高 Docker 内存或换 arm64 原生构建机；不要删依赖绕过 |
| `qemu-aarch64` 相关构建错误 | Linux 构建机未装 binfmt，执行第 7.2 节 `tonistiigi/binfmt` 命令 |
| `manifest ... unknown` / 拉取失败 | 该 tag 在所用源没有 arm64 变体，换源或替换镜像并同步更新 `images.txt` 与 compose |
| `volume-subpath` 报未知选项 | 见第 7.5 节 |
| `.env` 的密钥尾部多出 `\r`、脚本语法错误 | Windows 中转导致 CRLF，`sed -i 's/\r$//'` 修正后再导入 |
