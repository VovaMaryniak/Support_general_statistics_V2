package ua.supportstats.integration;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.service.ConversationService;
import ua.supportstats.service.IntegrationState;

/**
 * Viber-бот (REST Bot API). Viber не дає забирати повідомлення — він сам надсилає їх
 * на вебхук /webhooks/viber; адреса реєструється кнопкою на сторінці «Синхронізація».
 */
@Service
public class ViberService {
    private final ConversationService conversations;
    private final IntegrationState state;
    private final AppProperties props;
    private final RestClient.Builder restBuilder;

    public ViberService(ConversationService conversations, IntegrationState state, AppProperties props,
                        RestClient.Builder restBuilder) {
        this.conversations = conversations;
        this.state = state;
        this.props = props;
        this.restBuilder = restBuilder;
    }

    public boolean isEnabled() {
        return props.viber().enabled() && !props.viber().authToken().isBlank();
    }

    public boolean validSignature(byte[] body, String signature) {
        return WebhookSignatures.matches(props.viber().authToken(), body, signature);
    }

    /** Обробляє подію вебхука. @return true, якщо створено нове звернення */
    public boolean handle(JsonNode event) {
        state.touch("viber");
        if (!"message".equals(Json.text(event, "event"))) return false;
        JsonNode sender = event.path("sender");
        String id = Json.text(sender, "id");
        if (id.isEmpty()) return false;
        JsonNode msg = event.path("message");
        String text = Json.text(msg, "text");
        if (text.isEmpty()) {
            String type = Json.text(msg, "type");
            text = switch (type) {
                case "picture" -> "[фото]";
                case "video" -> "[відео]";
                case "file" -> "[файл " + Json.text(msg, "file_name") + "]";
                case "contact" -> "[контакт " + Json.text(msg, "contact", "phone_number") + "]";
                case "sticker" -> "[стікер]";
                case "location" -> "[локація]";
                default -> "[" + type + "]";
            };
        }
        String phone = Json.text(msg, "contact", "phone_number");
        Instant at = Instant.ofEpochMilli(event.path("timestamp").asLong(System.currentTimeMillis()));
        return conversations.record(new ConversationService.Message(Source.VIBER, "vb:" + id, "Viber",
                props.viber().botName(), at, Json.text(sender, "name"), phone, "", text, false, ""),
                conversations.chatGap());
    }

    /** Реєструє адресу вебхука у Viber. Повертає текст помилки або null, якщо все гаразд. */
    public String registerWebhook(String url) {
        JsonNode r = restBuilder.clone().baseUrl(props.viber().apiUrl()).build()
                .post().uri("/set_webhook")
                .header("X-Viber-Auth-Token", props.viber().authToken())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("url", url, "event_types", List.of("message", "conversation_started"),
                        "send_name", true, "send_photo", false))
                .retrieve().body(JsonNode.class);
        if (r == null) return "порожня відповідь Viber";
        return r.path("status").asInt(-1) == 0 ? null : Json.text(r, "status_message");
    }
}
