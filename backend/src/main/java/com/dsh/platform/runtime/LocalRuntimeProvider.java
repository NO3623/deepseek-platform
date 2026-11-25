package com.dsh.platform.runtime;

import com.dsh.platform.config.PlatformProperties;
import com.dsh.platform.domain.ChatSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Development mode: launch the harness CLI directly with a bundled Node 24.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "platform.runtime.mode", havingValue = "local")
public class LocalRuntimeProvider implements AgentRuntimeProvider {

    private final PlatformProperties properties;
    private final DataPaths dataPaths;
    private final ProxyTokenService proxyTokens;

    @Override
    public AgentRuntime start(ChatSession session, RuntimeListener listener) {
        PlatformProperties.Runtime runtime = properties.getRuntime();
        if (runtime.getLocal().getDshBin() == null || runtime.getLocal().getDshBin().isBlank()) {
            throw new IllegalStateException("平台未配置本地 DSH 入口，请设置 PLATFORM_LOCAL_DSH 或改用 docker 模式");
        }
        Path dshHome = dataPaths.dshHome(session.getUserId(), session.getId());
        Path workspace = dataPaths.workspaceDir(session.getUserId(), session.getId());

        List<String> command = new ArrayList<>();
        command.add(runtime.getLocal().getNodeBin());
        command.add(runtime.getLocal().getDshBin());
        command.add("--profile");
        command.add("sdk");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workspace.toFile());
        builder.environment().put("DSH_HOME", dshHome.toString());
        builder.environment().put("DSH_AGENTS_HOME", dshHome.resolve("agents").toString());
        builder.environment().put("DSH_MAX_TOKENS_AS_SUCCESS", "true");
        if (runtime.getLlmBaseUrl() != null && !runtime.getLlmBaseUrl().isBlank()) {
            builder.environment().put("DEEPSEEK_BASE_URL", runtime.getLlmBaseUrl());
            builder.environment().put("DEEPSEEK_API_KEY", proxyTokens.issue(session.getUserId(), session.getId()));
        }

        log.info("Starting local harness for session {} in {}", session.getId(), workspace);
        Process process;
        try {
            process = builder.start();
        } catch (Exception e) {
            throw new IllegalStateException("无法启动本地 DSH 进程: " + e.getMessage(), e);
        }

        JsonRpcConnection connection = new JsonRpcConnection(process.getOutputStream(), listener);
        connection.start(process.getInputStream(), process.getErrorStream());
        ProcessAgentRuntime agentRuntime = new ProcessAgentRuntime(session.getId(), workspace.toString(),
                process, connection, null);

        Thread waiter = new Thread(() -> {
            int exitCode = -1;
            try {
                exitCode = process.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            agentRuntime.markDead();
            listener.onExit(exitCode);
        }, "dsh-local-wait-" + session.getId());
        waiter.setDaemon(true);
        waiter.start();

        return agentRuntime;
    }
}
