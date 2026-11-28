package com.slisea.words;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLException;

/**
 * Blocking OpenAI-compatible client. Run off the UI thread, one instance per request.
 * baseUrl is the exact API prefix; only trailing slashes are removed, never add /v1.
 * TLS uses normal platform certificate/hostname validation; redirects are never followed.
 * Budgets: connect 8s, initial/idle read 120s, total request 10min (including heartbeats).
 * Streaming response bytes (including SSE framing/heartbeats) are capped at 2MiB;
 * decoded UTF-8 content at 64KiB and reasoning at 128KiB, independently. Violations,
 * truncation, cancellation and incomplete streams throw; never save their partial deltas.
 * Cancellation is permanent. Callers must also guard UI publication with their request
 * token, since cancel can race with a method that has already returned.
 */
public final class AiClient {
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_STREAM_BYTES = 2 * 1024 * 1024;
    private static final int MAX_CONTENT_BYTES = 64 * 1024;
    private static final int MAX_REASONING_BYTES = 128 * 1024;
    private final int connectMillis;
    private final int readMillis;
    private final int overallMillis;
    private volatile boolean cancelled;
    private volatile boolean expired;
    private volatile HttpURLConnection active;
    private boolean running;

    /** Receives incremental, untrusted provider text on the calling worker thread.
     * Missing fields are empty strings, never invented reasoning. Only the final
     * generateStreaming return value is eligible for persistence, not these deltas.
     */
    public interface Listener { void onDelta(String reasoning, String content); }

    public AiClient() { this(8000, 120000, 600000); }

    /** Package-only timing budgets (milliseconds) for deterministic localhost tests. */
    AiClient(int connectMillis, int readMillis, int overallMillis) {
        if (connectMillis < 1 || connectMillis > 8000 || readMillis < 1 || readMillis > 120000
                || overallMillis < 1 || overallMillis > 600000)
            throw new IllegalArgumentException("Invalid request timing budget");
        this.connectMillis = connectMillis;
        this.readMillis = readMillis;
        this.overallMillis = overallMillis;
    }

    public List<String> listModels(AiSettings settings) throws IOException {
        Object parsed = parse(request(settings, "/models", null, false, null));
        Object data = object(parsed).get("data");
        if (!(data instanceof List) || ((List<?>) data).size() > 500)
            throw failure("AI model list is invalid or too large");
        LinkedHashSet<String> ids = new LinkedHashSet<String>();
        for (Object item : (List<?>) data) {
            Object id = object(item).get("id");
            if (!(id instanceof String) || !saneId((String) id)) throw failure("AI model identifier is invalid");
            ids.add((String) id);
        }
        checkCancelled();
        return new ArrayList<String>(ids);
    }

    /** Compatibility API: a non-streaming request, with no reasoning-model token cap. */
    public String generate(AiSettings settings, String word) throws IOException {
        return request(settings, "/chat/completions", payload(settings, word, false), false, null);
    }

    /** Requests SSE, or bounded application/json fallback. Returns only final content. */
    public String generateStreaming(AiSettings settings, String word, Listener listener) throws IOException {
        return request(settings, "/chat/completions", payload(settings, word, true), true, listener);
    }

    private String payload(AiSettings settings, String word, boolean streaming) throws IOException {
        if (settings == null || !saneId(settings.model)) throw failure("Choose a valid AI model first");
        String user;
        try { user = AiPrompt.user(word); }
        catch (IllegalArgumentException e) { throw failure("Invalid vocabulary input"); }
        // Let the server choose its token budget. max_tokens and temperature are not
        // universally supported by reasoning models; never retry a billed POST.
        return "{\"model\":" + JsonCodec.quote(settings.model)
            + ",\"stream\":" + streaming + ",\"messages\":[{\"role\":\"system\",\"content\":"
            + JsonCodec.quote(AiPrompt.system()) + "},{\"role\":\"user\",\"content\":" + JsonCodec.quote(user) + "}]}";
    }

    public void cancel() {
        cancelled = true;
        HttpURLConnection connection = active;
        if (connection != null) connection.disconnect();
    }

    private String request(AiSettings settings, String suffix, String payload, boolean streaming,
            Listener listener) throws IOException {
        synchronized (this) {
            if (running) throw failure("AI client already has an active request");
            checkCancelled();
            running = true;
        }
        HttpURLConnection connection = null;
        ScheduledExecutorService watchdog = null;
        final Thread owner = Thread.currentThread();
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(overallMillis);
        try {
            URL endpoint = endpoint(settings, suffix);
            connection = (HttpURLConnection) endpoint.openConnection();
            active = connection;
            watchdog = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                public Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "words-ai-deadline");
                    thread.setDaemon(true);
                    return thread;
                }
            });
            watchdog.scheduleAtFixedRate(new Runnable() {
                public void run() {
                    if (owner.isInterrupted()) cancelled = true;
                    if (System.nanoTime() >= deadline) expired = true;
                    if (cancelled || expired) {
                        HttpURLConnection current = active;
                        if (current != null) current.disconnect();
                    }
                }
            }, 0, Math.min(25, overallMillis), TimeUnit.MILLISECONDS);
            check(deadline);
            connection.setConnectTimeout(Math.min(connectMillis, overallMillis));
            connection.setReadTimeout(Math.min(readMillis, overallMillis));
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod(payload == null ? "GET" : "POST");
            connection.setRequestProperty("Accept", streaming ? "text/event-stream, application/json" : "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("Connection", "close");
            if (settings.apiKey != null && !settings.apiKey.isEmpty())
                connection.setRequestProperty("Authorization", "Bearer " + settings.apiKey);
            if (payload != null) {
                byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                // Fixed length disables HttpURLConnection's automatic POST replay.
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) {
                    check(deadline);
                    output.write(bytes);
                }
            }
            int code = connection.getResponseCode();
            check(deadline);
            if (code < 200 || code >= 300) throw failure(httpMessage(code));
            int maxBytes = streaming ? MAX_STREAM_BYTES : MAX_BYTES;
            long declaredLength = connection.getContentLengthLong();
            if (declaredLength > maxBytes) throw failure("AI response exceeds size limit");
            String encoding = connection.getContentEncoding();
            if (encoding != null && !"identity".equalsIgnoreCase(encoding))
                throw failure("AI response encoding is unsupported");
            String media = connection.getContentType();
            if (media != null) media = media.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
            try (InputStream input = connection.getInputStream()) {
                if (streaming && "text/event-stream".equals(media))
                    return readEvents(input, deadline, declaredLength, listener);
                if (streaming && media != null && !"application/json".equals(media))
                    throw failure("AI response format is unsupported");
                String body = readBody(input, deadline, declaredLength, maxBytes);
                String result = payload == null ? body : completion(body, listener);
                check(deadline);
                return result;
            }
        } catch (IOException e) {
            check(deadline);
            if (e instanceof SafeIOException) throw failure(e.getMessage());
            if (e instanceof SocketTimeoutException) throw failure("AI connection or idle read timed out");
            if (e instanceof SSLException) throw failure("AI TLS certificate or handshake failed");
            // Never retain upstream messages/causes: they may contain URLs, keys or text.
            throw failure("AI network request failed");
        } catch (RuntimeException e) {
            check(deadline);
            throw failure("AI request could not be completed");
        } finally {
            active = null;
            if (watchdog != null) watchdog.shutdownNow();
            if (connection != null) connection.disconnect();
            synchronized (this) { running = false; }
        }
    }

    private String readBody(InputStream input, long deadline, long declaredLength, int limit) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            check(deadline);
            if (body.size() + count > limit) throw failure("AI response exceeds size limit");
            body.write(buffer, 0, count);
        }
        check(deadline);
        if (declaredLength >= 0 && body.size() != declaredLength)
            throw failure("AI response was truncated in transit");
        return decode(body.toByteArray());
    }

    /** Byte-oriented line framing avoids unbounded BufferedReader.readLine and
     * preserves multibyte UTF-8 split across network reads. CR, LF and CRLF work.
     */
    private String readEvents(InputStream input, long deadline, long declaredLength, Listener listener) throws IOException {
        StreamState state = new StreamState(listener);
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        StringBuilder data = new StringBuilder();
        String event = "";
        byte[] buffer = new byte[4096];
        int total = 0;
        boolean afterCr = false;
        boolean firstLine = true;
        int count;
        while ((count = input.read(buffer)) != -1) {
            check(deadline);
            total += count;
            if (total > MAX_STREAM_BYTES) throw failure("AI response exceeds size limit");
            for (int i = 0; i < count; i++) {
                int b = buffer[i] & 255;
                if (afterCr && b == '\n') { afterCr = false; continue; }
                afterCr = b == '\r';
                if (b != '\n' && b != '\r') { line.write(b); continue; }
                String text = decode(line.toByteArray());
                line.reset();
                if (firstLine && text.startsWith("\uFEFF")) text = text.substring(1);
                firstLine = false;
                if (text.isEmpty()) {
                    if ("error".equals(event)) throw failure("AI service reported a stream error");
                    if (data.length() > 0) {
                        String value = data.substring(0, data.length() - 1);
                        data.setLength(0);
                        if ("[DONE]".equals(value.trim())) {
                            check(deadline);
                            return state.result();
                        }
                        state.event(value);
                        check(deadline);
                    }
                    event = "";
                } else if (!text.startsWith(":")) {
                    int colon = text.indexOf(':');
                    String field = colon < 0 ? text : text.substring(0, colon);
                    String value = colon < 0 ? "" : text.substring(colon + 1);
                    if (value.startsWith(" ")) value = value.substring(1);
                    if ("data".equals(field)) data.append(value).append('\n');
                    else if ("event".equals(field)) event = value;
                }
            }
        }
        check(deadline);
        if (declaredLength >= 0 && total != declaredLength)
            throw failure("AI response was truncated in transit");
        // EOF does not dispatch a half event, even if its JSON happens to be valid.
        if (line.size() != 0 || data.length() != 0 || !event.isEmpty() || !state.finished)
            throw failure("AI stream ended before completion");
        return state.result();
    }

    private String completion(String body, Listener listener) throws IOException {
        Map<?, ?> root = object(parse(body));
        if (root.get("error") != null) throw failure("AI service reported a response error");
        Object choices = root.get("choices");
        if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) throw failure("AI returned no explanation");
        Map<?, ?> first = object(((List<?>) choices).get(0));
        StreamState state = new StreamState(listener);
        state.finished = finish(first.get("finish_reason"));
        if (!state.finished) throw failure("AI response ended before completion");
        state.append(object(first.get("message")));
        return state.result();
    }

    private static final class StreamState {
        private final Listener listener;
        private final StringBuilder content = new StringBuilder();
        private int contentBytes;
        private int reasoningBytes;
        private boolean finished;
        StreamState(Listener listener) { this.listener = listener; }
        void event(String data) throws IOException {
            Map<?, ?> root = object(parse(data));
            if (root.get("error") != null) throw failure("AI service reported a stream error");
            Object choices = root.get("choices");
            if (!(choices instanceof List)) throw failure("AI stream format is invalid");
            List<?> items = (List<?>) choices;
            for (int i = 0; i < items.size(); i++) {
                Map<?, ?> choice = object(items.get(i));
                // n is omitted from requests (one completion). Never concatenate
                // alternate choices into the saved explanation if a server sends them.
                Object index = choice.get("index");
                if (index != null ? !"0".equals(index.toString()) : i != 0) continue;
                boolean ended = finish(choice.get("finish_reason"));
                Object delta = choice.get("delta");
                if (delta != null) {
                    if (finished) {
                        Map<?, ?> fields = object(delta);
                        if (!text(fields.get("content")).isEmpty() || !reasoning(fields).isEmpty())
                            throw failure("AI stream contains text after completion");
                    } else append(object(delta));
                }
                finished |= ended;
            }
        }
        void append(Map<?, ?> delta) throws IOException {
            String c = text(delta.get("content"));
            String r = reasoning(delta);
            contentBytes += c.getBytes(StandardCharsets.UTF_8).length;
            reasoningBytes += r.getBytes(StandardCharsets.UTF_8).length;
            if (contentBytes > MAX_CONTENT_BYTES) throw failure("AI explanation exceeds offline storage limit");
            if (reasoningBytes > MAX_REASONING_BYTES) throw failure("AI reasoning exceeds size limit");
            content.append(c);
            if (listener != null && (!r.isEmpty() || !c.isEmpty())) listener.onDelta(r, c);
        }
        String result() throws IOException {
            String result = content.toString().trim();
            if (result.isEmpty()) throw failure("AI returned an empty explanation");
            return result;
        }
    }

    private static boolean finish(Object reason) throws IOException {
        if (reason == null) return false;
        if ("length".equals(reason)) throw failure("AI explanation was truncated; try another model");
        if ("content_filter".equals(reason)) throw failure("AI declined this explanation");
        if (!(reason instanceof String) || ((String) reason).isEmpty()) throw failure("AI completion status is invalid");
        return true;
    }
    private static String reasoning(Map<?, ?> fields) throws IOException {
        for (String key : new String[] {"reasoning_content", "reasoning", "reasoning_text"}) {
            Object value = fields.get(key);
            if (value != null) return text(value);
        }
        // usage.reasoning_tokens is metadata, not thought text. Do not synthesize it.
        return "";
    }
    private static String text(Object value) throws IOException {
        if (value == null) return "";
        if (value instanceof String) return (String) value;
        if (!(value instanceof List)) throw failure("AI explanation format is invalid");
        StringBuilder out = new StringBuilder();
        for (Object part : (List<?>) value) {
            Map<?, ?> section = object(part);
            Object type = section.get("type");
            if (type == null || "text".equals(type) || "output_text".equals(type)) {
                Object text = section.get("text");
                if (!(text instanceof String)) throw failure("AI explanation format is invalid");
                out.append((String) text);
            }
        }
        return out.toString();
    }
    private static String decode(byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) { throw failure("AI response contains invalid text"); }
    }
    private static Object parse(String text) throws IOException {
        try { return JsonCodec.parse(text); }
        catch (IOException e) { throw failure("AI response contains invalid JSON"); }
    }
    private URL endpoint(AiSettings settings, String suffix) throws IOException {
        if (settings == null || settings.baseUrl == null || settings.baseUrl.length() > 4096)
            throw failure("Configure an AI base URL first");
        if (settings.apiKey != null) {
            if (settings.apiKey.length() > 8192) throw failure("AI API key format is invalid");
            for (int i = 0; i < settings.apiKey.length(); i++) {
                char c = settings.apiKey.charAt(i);
                if (c < 33 || c > 126) throw failure("AI API key format is invalid");
            }
        }
        try {
            String base = settings.baseUrl.trim();
            URI uri = new URI(base);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || uri.getPort() > 65535)
                throw failure("AI base URL format is invalid");
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            return new URL(base + suffix);
        } catch (Exception e) { throw failure("AI base URL format is invalid"); }
    }
    private static boolean saneId(String id) {
        if (id == null || id.isEmpty() || id.length() > 200) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (Character.isISOControl(c) || Character.isWhitespace(c) || Character.isSurrogate(c)) return false;
        }
        return true;
    }
    private static Map<?, ?> object(Object value) throws IOException {
        if (!(value instanceof Map)) throw failure("AI response format is invalid");
        return (Map<?, ?>) value;
    }
    private void check(long deadline) throws IOException {
        if (System.nanoTime() >= deadline) expired = true;
        checkCancelled();
    }
    private void checkCancelled() throws IOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw failure("AI request cancelled");
        if (expired) throw failure("AI request deadline exceeded");
    }
    private static String httpMessage(int code) {
        if (code >= 300 && code < 400) return "AI redirects are not allowed (HTTP " + code + ")";
        if (code == 400) return "AI request parameters are incompatible (HTTP 400)";
        if (code == 401) return "AI authorization failed (HTTP 401)";
        if (code == 403) return "AI access is forbidden (HTTP 403)";
        if (code == 404) return "AI model or API route was not found (HTTP 404)";
        if (code == 429) return "AI service is rate limited (HTTP 429)";
        if (code >= 500) return "AI service is unavailable (HTTP " + code + ")";
        return "AI service request failed (HTTP " + code + ")";
    }
    private static IOException failure(String message) { return new SafeIOException(message); }
    private static final class SafeIOException extends IOException {
        private static final long serialVersionUID = 1L;
        SafeIOException(String message) { super(message); }
    }
}
