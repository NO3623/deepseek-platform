package com.dsh.platform.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "platform")
public class PlatformProperties {

    /** Root directory for per-user libraries, dsh homes and session workspaces. */
    private String dataDir = "./data";

    /** Token used by the admin console. */
    private String adminToken = "change-me-admin-token";

    private Proxy proxy = new Proxy();
    private Runtime runtime = new Runtime();
    private Credentials credentials = new Credentials();
    private Regression regression = new Regression();

    @Getter
    @Setter
    public static class Credentials {
        /** AES key material for encrypting user tokens and notification targets. */
        private String encryptionKey = "";
    }

    @Getter
    @Setter
    public static class Regression {
        /** Allow webhook targets that resolve to localhost or private networks (dev only). */
        private boolean allowPrivateWebhooks = false;
    }

    @Getter
    @Setter
    public static class Proxy {
        /** Shared secret used to sign per-user LLM proxy tokens. */
        private String signingSecret = "change-me-proxy-secret";
        /** Internal base URL of the llm-proxy service (admin config relay). */
        private String adminUrl = "http://llm-proxy:8081";
    }

    @Getter
    @Setter
    public static class Runtime {
        /** docker | local | mock */
        private String mode = "docker";
        private String image = "dsh-runtime:0.2.2-rc.1";
        private String network = "dsh-internal";
        private String dockerBin = "docker";
        /** Path where dataDir is mounted inside session containers. */
        private String dataMount = "/data";
        /**
         * When the backend itself runs in a container, the host path of dataDir is not
         * valid for the outer Docker daemon. Set this to the named volume holding the
         * same data (e.g. "platform-data") so session containers mount the volume.
         */
        private String dataVolume = "";
        private String sessionUser = "1000:1000";
        private String memory = "2g";
        private String cpus = "2";
        private int pidsLimit = 256;
        private int startupTimeoutSeconds = 90;
        private int idleTimeoutMinutes = 30;
        private int maxConcurrentGlobal = 8;
        private int maxConcurrentPerUser = 2;
        private String model = "deepseek-v4.1-flash";
        /** Optional adapter-specific reasoning effort (e.g. low/high/max). */
        private String reasoningEffort = "";
        private String provider = "deepseek-official";
        /** Optional override for the Messages compatible endpoint (points at llm-proxy). */
        private String llmBaseUrl = "";
        private Local local = new Local();

        public Duration startupTimeout() {
            return Duration.ofSeconds(startupTimeoutSeconds);
        }

        public Duration idleTimeout() {
            return Duration.ofMinutes(idleTimeoutMinutes);
        }
    }

    @Getter
    @Setter
    public static class Local {
        private String nodeBin = "node";
        private String dshBin = "";
    }
}
