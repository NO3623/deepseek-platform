# 文档索引

## 设计与开发

- [大数据测试智能体工作流升级设计](design/agent-workflow-design.md)：目标架构、阶段状态、数据模型、AST/画像、上下文、安全边界与分期路线。
- [Agent 工作流升级开发指南](development/agent-workflow-development-guide.md)：本地开发、代码边界、里程碑任务、API 约定、测试计划、发布和 Definition of Done。
- [门户模块设计](design/portal-modules-design.md)：顶部导航、凭证配置、归档、回归计划与执行记录、安全边界和首版 dry-run 语义。
- [门户模块开发指南](development/portal-modules-development-guide.md)：模块结构、配置项、凭证/归档/回归 API、测试与验收步骤。
- [内网离线部署与调试指南](development/intranet-offline-deployment-guide.md)：无 Maven/npm/Docker Hub 访问时的镜像离线交付、内网启动、Mock/真实 DSH 验收、更新和回滚；含 amd64 手工流程与 arm64（`offline/arm64/` 脚本化流程）。

## DSH 调研

- [DSH CLI 调研](research/dsh-cli.md)
- [DSH SDK JSON-RPC Server 调研](research/sdk-jsonrpc-server.md)
- [DSH SDK 协议调研](research/sdk-protocol.md)
- [DSH Web App 调研](research/web-app.md)
