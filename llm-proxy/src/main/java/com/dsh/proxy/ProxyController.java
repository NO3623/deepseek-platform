package com.dsh.proxy;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayInputStream;
import java.io.SequenceInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Streams DeepSeek Messages / Files API traffic to the upstream endpoint while
 * swapping the per-user platform token for the real platform key.
 */
@Slf4j
@RestController
public class ProxyController {

    private static final Set<String> HOP_BY_HOP = Set.of(
            "host", "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailer", "transfer-encoding", "upgrade", "content-length",
            "accept-encoding", "x-api-key", "authorization");

    private static final Set<String> BLOCKED_RESPONSE_HEADERS = Set.of(
            "connection", "keep-alive", "transfer-encoding", "content-length",
            "content-encoding", "proxy-authenticate", "trailer", "upgrade");
    private static final Pattern HTTP_HEADER_NAME =
            Pattern.compile("^[!#$%&'*+.^_`|~0-9A-Za-z-]+$");

    private final ProxyTokenVerifier verifier;
    private final ProxySettings settings;
    private final UsageReporter usageReporter;
    private final ObjectMapper mapper;
    private final HttpClient client;

    public ProxyController(ProxyTokenVerifier verifier,
                           ProxySettings settings,
                           UsageReporter usageReporter,
                           ObjectMapper mapper,
                           @Value("${proxy.connect-timeout-seconds:20}") long connectTimeoutSeconds) {
        this.verifier = verifier;
        this.settings = settings;
        this.usageReporter = usageReporter;
        this.mapper = mapper;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeoutSeconds))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        if (!settings.configured()) {
            log.warn("DEEPSEEK_API_KEY is empty; proxied requests will fail upstream authentication");
        }
    }

    @RequestMapping(value = "/anthropic/**", method = {RequestMethod.GET, RequestMethod.POST, RequestMethod.PUT,
            RequestMethod.PATCH, RequestMethod.DELETE})
    public void proxy(HttpServletRequest request, HttpServletResponse response) throws Exception {
        String path = request.getRequestURI();
        String prefix = "/anthropic";
        String suffix = path.length() > prefix.length() ? path.substring(prefix.length()) : "/";
        String query = request.getQueryString();
        String target = settings.upstream() + suffix + (query == null || query.isBlank() ? "" : "?" + query);

        String token = request.getHeader("x-api-key");
        if (token == null || token.isBlank()) {
            String authorization = request.getHeader("authorization");
            if (authorization != null && authorization.toLowerCase(Locale.ROOT).startsWith("bearer ")) {
                token = authorization.substring(7).trim();
            }
        }
        Optional<ProxyTokenVerifier.Verified> verified = verifier.verify(token);
        if (verified.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid proxy token\"}}");
            return;
        }
        UUID userId = verified.get().userId();

        long started = System.nanoTime();
        HttpRequest upstreamRequest = buildRequest(request, target, verified.get());
        HttpResponse<InputStream> upstreamResponse =
                client.send(upstreamRequest, HttpResponse.BodyHandlers.ofInputStream());
        InputStream upstreamBody = upstreamResponse.body();
        if (upstreamResponse.statusCode() >= 400) {
            byte[] errorPrefix = upstreamBody.readNBytes(8192);
            logUpstreamError(upstreamResponse.statusCode(), errorPrefix);
            upstreamBody = new SequenceInputStream(new ByteArrayInputStream(errorPrefix), upstreamBody);
        }

        response.setStatus(upstreamResponse.statusCode());
        upstreamResponse.headers().map().forEach((name, values) -> {
            // Java's HTTP/2 client can expose pseudo/status metadata with an empty
            // name. Never serialize pseudo-headers into the downstream HTTP/1 response.
            if (name == null || !HTTP_HEADER_NAME.matcher(name).matches()
                    || BLOCKED_RESPONSE_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
                return;
            }
            for (String value : values) {
                if (value != null && value.chars().noneMatch(ch -> ch == '\r' || ch == '\n' || ch == 0)) {
                    response.addHeader(name, value);
                }
            }
        });
        response.setHeader("X-Proxy-User", userId.toString());

        String contentType = upstreamResponse.headers().firstValue("content-type").orElse("");
        boolean trackUsage = "POST".equalsIgnoreCase(request.getMethod())
                && suffix.split("\\?", 2)[0].endsWith("/v1/messages")
                && upstreamResponse.statusCode() >= 200 && upstreamResponse.statusCode() < 300;
        UsageTracker usageTracker = trackUsage
                ? new UsageTracker(mapper, contentType.toLowerCase(Locale.ROOT).contains("text/event-stream"))
                : null;
        UUID usageRequestId = trackUsage ? UUID.randomUUID() : null;
        boolean bodyCompleted = false;
        try (InputStream body = upstreamBody; OutputStream out = response.getOutputStream()) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = body.read(buffer)) != -1) {
                if (usageTracker != null) {
                    usageTracker.accept(buffer, 0, read);
                }
                out.write(buffer, 0, read);
                out.flush();
            }
            bodyCompleted = true;
        } catch (Exception e) {
            // client disconnect or upstream reset: nothing left to send
            log.debug("Proxy stream ended early for {}: {}", target, e.getMessage());
        } finally {
            if (bodyCompleted && usageTracker != null) {
                usageReporter.report(usageRequestId, userId, usageTracker.finish());
            }
            long millis = (System.nanoTime() - started) / 1_000_000L;
            log.info("{} {} -> {} in {} ms (user {})", request.getMethod(), request.getRequestURI(),
                    upstreamResponse.statusCode(), millis, userId);
        }
    }

    /** Log only upstream error identifiers, never request or response content. */
    private void logUpstreamError(int status, byte[] prefix) {
        String type = "unknown";
        String code = "unknown";
        String message = "unavailable";
        try {
            JsonNode error = mapper.readTree(prefix).path("error");
            if (error.isTextual()) {
                type = error.asText();
            } else {
                type = error.path("type").asText(type);
                code = error.path("code").asText(code);
                message = error.path("message").asText(message);
            }
        } catch (Exception ignored) {
            // Non-JSON upstream errors are still identified by their HTTP status.
        }
        message = message.replaceAll("(?i)(?:oc_)?sk_[A-Za-z0-9_-]{8,}", "<redacted-key>")
                .replaceAll("pk_[A-Za-z0-9_-]+", "<redacted-proxy-token>")
                .replaceAll("[\\r\\n\\t]+", " ");
        if (message.length() > 240) message = message.substring(0, 240) + "…";
        log.warn("LLM upstream rejected request: HTTP {}, type={}, code={}, message={}",
                status, type, code, message);
    }

    private HttpRequest buildRequest(HttpServletRequest request, String target,
                                     ProxyTokenVerifier.Verified verified) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(target));
        Enumeration<String> names = request.getHeaderNames();
        if (names != null) {
            for (String name : Collections.list(names)) {
                if (HOP_BY_HOP.contains(name.toLowerCase(Locale.ROOT))
                        || name.equalsIgnoreCase("anthropic-version")) {
                    continue;
                }
                Enumeration<String> values = request.getHeaders(name);
                for (String value : Collections.list(values)) {
                    builder.header(name, value);
                }
            }
        }
        builder.setHeader("x-api-key", settings.apiKey());
        builder.setHeader("authorization", "Bearer " + settings.apiKey());
        builder.setHeader("user-agent", "dsh-platform-llm-proxy/1.0");
        if (request.getHeader("x-opencode-session") == null
                || request.getHeader("x-opencode-session").isBlank()) {
            String sessionHeader = verified.sessionId() != null
                    ? verified.sessionId().toString()
                    : verified.userId().toString();
            builder.setHeader("x-opencode-session", sessionHeader);
        }
        builder.setHeader("anthropic-version", request.getHeader("anthropic-version") == null
                ? "2023-06-01" : request.getHeader("anthropic-version"));

        String method = request.getMethod();
        HttpRequest.BodyPublisher publisher = switch (method) {
            case "POST", "PUT", "PATCH" -> HttpRequest.BodyPublishers.ofInputStream(() -> {
                try {
                    return request.getInputStream();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            default -> HttpRequest.BodyPublishers.noBody();
        };
        builder.method(method, publisher);
        return builder.build();
    }
}
