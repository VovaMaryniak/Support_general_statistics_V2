package ua.supportstats.integration;

import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.service.Retry;

/** Telegram Bot API: GET {apiUrl}/bot{token}/getUpdates. */
public class RestTelegramClient implements TelegramClient {
    private final RestClient http;

    public RestTelegramClient(RestClient.Builder builder, AppProperties.Telegram cfg) {
        if (cfg.botToken().isBlank()) throw new IllegalStateException("Не задано TELEGRAM_BOT_TOKEN");
        this.http = builder.baseUrl(cfg.apiUrl() + "/bot" + cfg.botToken()).build();
    }

    @Override
    public JsonNode getUpdates(long offset) throws Exception {
        JsonNode body = Retry.call(() -> http.get()
                .uri(u -> u.path("/getUpdates").queryParam("offset", offset).queryParam("limit", 100)
                        .queryParam("timeout", 0).build())
                .retrieve().body(JsonNode.class));
        if (body == null || !body.path("ok").asBoolean(false)) {
            throw new IllegalStateException("Telegram: " + (body == null ? "порожня відповідь" : Json.text(body, "description")));
        }
        return body.path("result");
    }
}
