package ua.supportstats.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.service.Retry;

/**
 * Binotel API 4.0: POST {apiUrl}/stats/incoming-calls-for-period.json та outgoing-calls-for-period.json
 * з тілом {key, secret, startTime, stopTime}.
 * Час — Unix time; період ріжемо на шматки до доби. Формат відповіді звірити з реальними даними.
 */
public class RestBinotelClient implements BinotelClient {
    static final Duration MAX_CHUNK = Duration.ofHours(24);

    private final RestClient http;
    private final AppProperties.Binotel cfg;

    public RestBinotelClient(RestClient.Builder builder, AppProperties.Binotel cfg) {
        if (cfg.key().isBlank() || cfg.secret().isBlank()) {
            throw new IllegalStateException("Не задано BINOTEL_KEY або BINOTEL_SECRET");
        }
        this.cfg = cfg;
        this.http = builder.baseUrl(cfg.apiUrl()).build();
    }

    @Override
    public void incomingCalls(Instant start, Instant end, Consumer<JsonNode> handler) throws Exception {
        calls("/stats/incoming-calls-for-period.json", start, end, handler);
    }

    @Override
    public void outgoingCalls(Instant start, Instant end, Consumer<JsonNode> handler) throws Exception {
        calls("/stats/outgoing-calls-for-period.json", start, end, handler);
    }

    private void calls(String path, Instant start, Instant end, Consumer<JsonNode> handler) throws Exception {
        Instant cursor = start;
        while (cursor.isBefore(end)) {
            Instant chunkEnd = cursor.plus(MAX_CHUNK).isBefore(end) ? cursor.plus(MAX_CHUNK) : end;
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("key", cfg.key());
            body.put("secret", cfg.secret());
            body.put("startTime", cursor.getEpochSecond());
            body.put("stopTime", chunkEnd.getEpochSecond());
            JsonNode data = Retry.call(() -> http.post().uri(path)
                    .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class));
            if (!"success".equals(Json.text(data, "status"))) {
                throw new IllegalStateException("Binotel: " + Json.text(data, "code") + " " + Json.text(data, "message"));
            }
            data.path("callDetails").forEach(handler);
            cursor = chunkEnd;
        }
    }
}
