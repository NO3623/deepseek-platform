package com.dsh.platform.runtime;

import com.dsh.platform.config.PlatformProperties;
import com.dsh.platform.domain.ChatSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Runs one harness container per session with a locked down container profile.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "platform.runtime.mode", havingValue = "docker", matchIfMissing = true)
public class DockerRuntimeProvider implements AgentRuntimeProvider {

    private final PlatformProperties properties;
    private final DataPaths dataPaths;
    private final ProxyTokenService proxyTokens;

    @Override
    public AgentRuntime start(ChatSession session, RuntimeListener listener) {
        cleanup(session.getId());
        PlatformProperties.Runtime runtime = properties.getRuntime();
        Path sessionDir = dataPaths.sessionDir(session.getUserId(), session.getId());
        Path dshHome = dataPaths.dshHome(session.getUserId(), session.getId());
        Path workspace = dataPaths.workspaceDir(session.getUserId(), session.getId());
        String containerSessionDir = dataPaths.containerPath(sessionDir);
        String containerName = containerName(session.getId());

        List<String> command = new ArrayList<>();
        command.add(runtime.getDockerBin());
        command.add("run");
        command.add("-i");
        command.add("--rm");
        command.add("--name");
        command.add(containerName);
        command.add("--network");
        command.add(runtime.getNetwork());
        command.add("--read-only");
        command.add("--tmpfs");
        command.add("/tmp:rw,size=512m");
        command.add("--user");
        command.add(runtime.getSessionUser());
        command.add("--cap-drop");
        command.add("ALL");
        command.add("--security-opt");
        command.add("no-new-privileges");
        command.add("--memory");
        command.add(runtime.getMemory());
        command.add("--cpus");
        command.add(runtime.getCpus());
        command.add("--pids-limit");
        command.add(String.valueOf(runtime.getPidsLimit()));
        command.add("--stop-timeout");
        command.add("15");
        // Mount only this session's directory. With a named volume we use
        // volume-subpath so the container cannot read other users' or sessions'
        // files; a bind mount is used when running against a local data dir.
        command.add("--mount");
        String dataVolume = runtime.getDataVolume();
        if (dataVolume != null && !dataVolume.isBlank()) {
            command.add("type=volume,src=" + dataVolume
                    + ",dst=" + containerSessionDir
                    + ",volume-subpath=" + dataPaths.relativePath(sessionDir));
        } else {
            command.add("type=bind,src=" + sessionDir + ",dst=" + containerSessionDir);
        }
        command.add("-e");
        command.add("DSH_HOME=" + dataPaths.containerPath(dshHome));
        command.add("-e");
        command.add("DSH_AGENTS_HOME=" + dataPaths.containerPath(dshHome) + "/agents");
        command.add("-e");
        command.add("HOME=/tmp");
        command.add("-e");
        command.add("DSH_MAX_TOKENS_AS_SUCCESS=true");
        for (String env : harnessEnvironment(session)) {
            command.add("-e");
            command.add(env);
        }
        command.add("-w");
        command.add(dataPaths.containerPath(workspace));
        command.add(runtime.getImage());
        command.add("--profile");
        command.add("sdk");
        // OpenCode Go is a strict compatible gateway, not the native DeepSeek
        // endpoint. Omit DeepSeek-only session-log and package-inventory fields.
        command.add("--patch");
        command.add("/opt/dsh-platform/opencode-go.patch.yml");

        log.info("Starting harness container {} for session {}", containerName, session.getId());
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(dataPaths.getDataDir().toFile());
        builder.redirectErrorStream(false);
        Process process;
        try {
            process = builder.start();
        } catch (Exception e) {
            throw new IllegalStateException("无法启动 DSH 容器，请确认 Docker 守护进程可用: " + e.getMessage(), e);
        }

        JsonRpcConnection connection = new JsonRpcConnection(process.getOutputStream(), listener);
        connection.start(process.getInputStream(), process.getErrorStream());
        ProcessAgentRuntime agentRuntime = new ProcessAgentRuntime(session.getId(),
                dataPaths.containerPath(workspace), process, connection,
                () -> removeContainer(containerName));

        Thread waiter = new Thread(() -> {
            int exitCode = -1;
            try {
                exitCode = process.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            agentRuntime.markDead();
            listener.onExit(exitCode);
        }, "dsh-container-wait-" + session.getId());
        waiter.setDaemon(true);
        waiter.start();

        return agentRuntime;
    }

    private List<String> harnessEnvironment(ChatSession session) {
        List<String> env = new ArrayList<>();
        PlatformProperties.Runtime runtime = properties.getRuntime();
        // The real platform key must never enter a user container. In docker
        // mode the harness always talks to llm-proxy with a per-user token.
        if (runtime.getLlmBaseUrl() == null || runtime.getLlmBaseUrl().isBlank()) {
            throw new IllegalStateException(
                    "docker 运行时必须配置 platform.runtime.llm-base-url 指向 llm-proxy");
        }
        env.add("DEEPSEEK_BASE_URL=" + runtime.getLlmBaseUrl());
        env.add("DEEPSEEK_API_KEY=" + proxyTokens.issue(session.getUserId(), session.getId()));
        return env;
    }

    @Override
    public void cleanup(UUID sessionId) {
        removeContainer(containerName(sessionId));
    }

    private void removeContainer(String name) {
        try {
            Process process = new ProcessBuilder(properties.getRuntime().getDockerBin(), "rm", "-f", name)
                    .redirectErrorStream(true)
                    .start();
            process.waitFor(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("Container cleanup skipped for {}: {}", name, e.getMessage());
        }
    }

    private String containerName(UUID sessionId) {
        return "dsh-" + sessionId;
    }

    static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
