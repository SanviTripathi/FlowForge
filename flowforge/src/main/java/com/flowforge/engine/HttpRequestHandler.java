package com.flowforge.engine;

import java.io.IOException;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Makes a configured HTTP request and publishes the response as one downstream row. */
public final class HttpRequestHandler implements TaskHandler {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_REDIRECTS = 5;

    @Override public String taskType() { return "http"; }

    public static boolean isLoopbackAllowed() {
        return Boolean.getBoolean("flowforge.http.allowLoopback") ||
               "true".equalsIgnoreCase(System.getenv("FLOWFORGE_HTTP_ALLOW_LOOPBACK"));
    }

    public static boolean isBlockedAddress(InetAddress addr) {
        if (addr == null) return true;
        if (addr.isLoopbackAddress()) {
            return !isLoopbackAllowed();
        }
        if (addr.isAnyLocalAddress()) return true;
        if (addr.isLinkLocalAddress()) return true;
        if (addr.isSiteLocalAddress()) return true;

        byte[] bytes = addr.getAddress();
        if (bytes.length == 16) {
            boolean isV4Mapped = true;
            for (int i = 0; i < 10; i++) if (bytes[i] != 0) { isV4Mapped = false; break; }
            if (isV4Mapped && bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff) {
                byte[] v4 = Arrays.copyOfRange(bytes, 12, 16);
                try {
                    return isBlockedAddress(InetAddress.getByAddress(v4));
                } catch (UnknownHostException e) {
                    return true;
                }
            }
            int b0 = bytes[0] & 0xff;
            // IPv6 unique local (fc00::/7)
            if ((b0 & 0xfe) == 0xfc) return true;
            // IPv6 multicast (ff00::/8)
            if (b0 == 0xff) return true;
        }

        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xff;
            int b1 = bytes[1] & 0xff;
            int b2 = bytes[2] & 0xff;
            // 0.0.0.0/8
            if (b0 == 0) return true;
            // 100.64.0.0/10 (Carrier Grade NAT)
            if (b0 == 100 && (b1 >= 64 && b1 <= 127)) return true;
            // 169.254.0.0/16 (Link local / cloud metadata)
            if (b0 == 169 && b1 == 254) return true;
            // 192.0.0.0/24 (IETF assignments), 192.0.2.0/24 (TEST-NET-1)
            if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) return true;
            // 198.18.0.0/15 (Benchmarking)
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return true;
            // 198.51.100.0/24 (TEST-NET-2)
            if (b0 == 198 && b1 == 51 && b2 == 100) return true;
            // 203.0.113.0/24 (TEST-NET-3)
            if (b0 == 203 && b1 == 0 && b2 == 113) return true;
            // 224.0.0.0/4 (Multicast)
            if (b0 >= 224 && b0 <= 239) return true;
            // 240.0.0.0/4 (Reserved)
            if (b0 >= 240) return true;
        }
        return false;
    }

    public static boolean isBlockedHost(String rawHost) {
        if (rawHost == null || rawHost.isBlank()) return true;
        String host = rawHost.toLowerCase(Locale.ROOT).trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.equals("localhost") || host.endsWith(".localhost")) {
            return !isLoopbackAllowed();
        }
        if (host.endsWith(".local") || host.endsWith(".internal") ||
            host.equals("metadata.google.internal") || host.equals("metadata")) {
            return true;
        }
        if (host.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$") || host.contains(":")) {
            try {
                InetAddress addr = InetAddress.getByName(host);
                return isBlockedAddress(addr);
            } catch (UnknownHostException ignored) {
                return true;
            }
        }
        return false;
    }

    public static void validateSsrfSafe(URI uri) {
        if (uri == null) throw new IllegalArgumentException("HTTP task URI cannot be null");
        String scheme = uri.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("HTTP task url must be an http(s) URL");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("HTTP task url cannot contain embedded credentials");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("HTTP task url must contain a valid host");
        }
        if (isBlockedHost(host)) {
            throw new IllegalArgumentException("HTTP task URL targets a blocked address (SSRF protection): " + host);
        }
    }

    public static void validateSsrfForExecution(URI uri) {
        validateSsrfSafe(uri);
        String host = uri.getHost();
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses == null || addresses.length == 0) {
                throw new IllegalStateException("HTTP request failed: unable to resolve host " + host);
            }
            for (InetAddress addr : addresses) {
                if (isBlockedAddress(addr)) {
                    throw new IllegalStateException("HTTP request blocked by SSRF protection: " + host + " resolves to blocked address " + addr.getHostAddress());
                }
            }
        } catch (UnknownHostException e) {
            throw new IllegalStateException("HTTP request failed: unknown host " + host, e);
        }
    }

    @Override public void validateConfig(Map<String, Object> config) {
        TaskHandler.rejectUnsupportedFields(config, Set.of("url", "method", "headers", "queryParams", "body", "timeoutMs", "retries", "retryDelayMs"), taskType());
        Object rawUrl = config.get("url");
        if (!(rawUrl instanceof String url) || url.isBlank()) throw new IllegalArgumentException("HTTP task requires a non-empty url");
        URI uri;
        try { uri = URI.create(url); } catch (RuntimeException e) { throw new IllegalArgumentException("HTTP task url is not a valid URI"); }
        validateSsrfSafe(uri);
        Object method = config.getOrDefault("method", "GET");
        if (!(method instanceof String text) || !Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD").contains(text.toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("HTTP task method must be GET, POST, PUT, PATCH, DELETE, or HEAD");
        }
        validateStringMap(config.get("headers"), "headers");
        validateStringMap(config.get("queryParams"), "queryParams");
        if (config.containsKey("body") && !(config.get("body") instanceof String)) throw new IllegalArgumentException("HTTP task body must be a string");
        if (config.containsKey("body") && Set.of("GET","HEAD").contains(method.toString().toUpperCase(Locale.ROOT))) throw new IllegalArgumentException("HTTP task GET and HEAD methods cannot include a body");
        integer(config, "timeoutMs", 100, 120000);
        integer(config, "retries", 0, 5);
        integer(config, "retryDelayMs", 0, 30000);
    }

    @Override public TaskOutput execute(TaskExecutionRequest request) throws Exception {
        Map<String, Object> config = request.getConfig();
        String initialMethod = Objects.toString(config.getOrDefault("method", "GET")).toUpperCase(Locale.ROOT);
        URI initialUri = appendQuery(URI.create(config.get("url").toString()), config.get("queryParams"));
        int timeoutMs = number(config, "timeoutMs", 5000);
        int retries = number(config, "retries", 0);
        int delayMs = number(config, "retryDelayMs", 250);
        Exception lastError = null;

        for (int attempt = 0; attempt <= retries; attempt++) {
            try {
                URI currentUri = initialUri;
                String currentMethod = initialMethod;
                String body = Objects.toString(config.get("body"), "");
                HttpRequest.BodyPublisher currentPublisher = config.containsKey("body")
                        ? HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)
                        : HttpRequest.BodyPublishers.noBody();
                int redirectCount = 0;
                HttpResponse<String> response = null;

                while (true) {
                    validateSsrfForExecution(currentUri);
                    HttpRequest.Builder builder = HttpRequest.newBuilder(currentUri).timeout(Duration.ofMillis(timeoutMs));
                    if (config.get("headers") instanceof Map<?, ?> headers) {
                        for (Map.Entry<?, ?> header : headers.entrySet()) {
                            builder.header(header.getKey().toString(), header.getValue().toString());
                        }
                    }
                    response = CLIENT.send(builder.method(currentMethod, currentPublisher).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                    int statusCode = response.statusCode();
                    if (statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308) {
                        if (redirectCount >= MAX_REDIRECTS) {
                            throw new IllegalStateException("HTTP request exceeded maximum redirects (" + MAX_REDIRECTS + ")");
                        }
                        Optional<String> location = response.headers().firstValue("Location");
                        if (location.isPresent() && !location.get().isBlank()) {
                            URI targetUri = currentUri.resolve(location.get());
                            validateSsrfForExecution(targetUri);
                            currentUri = targetUri;
                            redirectCount++;
                            if (statusCode == 303 || ((statusCode == 301 || statusCode == 302) && "POST".equals(currentMethod))) {
                                currentMethod = "GET";
                                currentPublisher = HttpRequest.BodyPublishers.noBody();
                            }
                            continue;
                        }
                    }
                    break;
                }

                if (response.statusCode() >= 500 && attempt < retries) {
                    pause(delayMs);
                    continue;
                }
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException("HTTP request returned status " + response.statusCode() + (response.body().isBlank() ? "" : ": " + abbreviate(response.body())));
                }
                String contentType = response.headers().firstValue("Content-Type").orElse("");
                Map<String, String> record = new LinkedHashMap<>();
                record.put("statusCode", Integer.toString(response.statusCode()));
                record.put("contentType", contentType);
                record.put("responseHeaders", serializeHeaders(response.headers().map()));
                record.put("body", response.body());
                Map<String, Object> metrics = new LinkedHashMap<>();
                metrics.put("httpStatus", response.statusCode());
                metrics.put("responseBytes", response.body().getBytes(StandardCharsets.UTF_8).length);
                metrics.put("attempts", attempt + 1);
                return new TaskOutput(List.of(record), List.of(), metrics, null,
                        "HTTP " + initialMethod + " returned " + response.statusCode(), List.of("statusCode", "contentType", "responseHeaders", "body"));
            } catch (IllegalStateException e) {
                if (e.getMessage() != null && e.getMessage().contains("SSRF")) throw e;
                lastError = e;
                if (attempt >= retries) throw e;
                pause(delayMs);
            } catch (java.io.IOException e) {
                lastError = e;
                if (attempt >= retries) throw new IllegalStateException("HTTP request failed after " + (attempt + 1) + " attempt(s): " + Objects.toString(e.getMessage(), e.getClass().getSimpleName()), e);
                pause(delayMs);
            }
        }
        throw new IllegalStateException("HTTP request failed: " + Objects.toString(lastError, "unknown error"));
    }

    private static URI appendQuery(URI uri, Object rawParameters) {
        if (!(rawParameters instanceof Map<?, ?> parameters) || parameters.isEmpty()) return uri;
        List<String> parts = new ArrayList<>();
        for (Map.Entry<?, ?> entry : parameters.entrySet()) {
            String key = encode(entry.getKey().toString());
            Object value = entry.getValue();
            if (value instanceof Collection<?> values) for (Object item : values) parts.add(key + "=" + encode(Objects.toString(item, "")));
            else parts.add(key + "=" + encode(Objects.toString(value, "")));
        }
        String query = uri.getRawQuery();
        String base = uri.toString();
        int fragmentIndex = base.indexOf('#');
        String fragment = fragmentIndex < 0 ? "" : base.substring(fragmentIndex);
        String withoutFragment = fragmentIndex < 0 ? base : base.substring(0, fragmentIndex);
        return URI.create(withoutFragment + (query == null || query.isEmpty() ? "?" : "&") + String.join("&", parts) + fragment);
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static void validateStringMap(Object value, String name) {
        if (value == null) return;
        if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException("HTTP task " + name + " must be an object");
        for (Map.Entry<?, ?> entry : map.entrySet()) if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String)) throw new IllegalArgumentException("HTTP task " + name + " keys and values must be strings");
    }
    private static void integer(Map<String, Object> config, String key, int min, int max) {
        if (!config.containsKey(key)) return;
        Object value = config.get(key);
        if (!(value instanceof Number number) || number.doubleValue() != number.intValue() || number.intValue() < min || number.intValue() > max) {
            throw new IllegalArgumentException("HTTP task " + key + " must be an integer between " + min + " and " + max);
        }
    }
    private static int number(Map<String, Object> config, String key, int fallback) { return config.get(key) instanceof Number n ? n.intValue() : fallback; }
    private static void pause(int millis) throws InterruptedException {
        if (millis <= 0) return;
        try { Thread.sleep(millis); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw e; }
    }
    private static String abbreviate(String value) { return value.length() <= 300 ? value : value.substring(0, 300) + "…"; }
    private static String serializeHeaders(Map<String, List<String>> headers) {
        try { return JSON.writeValueAsString(headers); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Could not serialize HTTP response headers", e); }
    }
}
