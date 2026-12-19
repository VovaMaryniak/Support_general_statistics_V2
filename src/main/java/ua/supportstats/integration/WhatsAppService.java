package ua.supportstats.integration;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.service.ConversationService;
import ua.supportstats.service.IntegrationState;

/**
 * WhatsApp Business Cloud API (Meta). Повідомлення приходять на вебхук /webhooks/whatsapp;
 * адреса й WHATSAPP_VERIFY_TOKEN вказуються в налаштуваннях застосунку на developers.facebook.com.
 */
@Service
public class WhatsAppService {
    private final ConversationService conversations;
    private final IntegrationState state;
    private final AppProperties props;

    public WhatsAppService(ConversationService conversations, IntegrationState state, AppProperties props) {
        this.conversations = conversations;
        this.state = state;
        this.props = props;
    }

    public boolean isEnabled() {
        return props.whatsapp().enabled() && !props.whatsapp().verifyToken().isBlank()
                && !props.whatsapp().appSecret().isBlank();
    }

    public boolean validVerifyToken(String token) {
        return token != null && java.security.MessageDigest.isEqual(
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                props.whatsapp().verifyToken().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Заголовок X-Hub-Signature-256 має вигляд "sha256=<hex>". */
    public boolean validSignature(byte[] body, String header) {
        if (header == null || !header.startsWith("sha256=")) return false;
        return WebhookSignatures.matches(props.whatsapp().appSecret(), body, header.substring(7));
    }

    /** @return кількість створених звернень */
    public int handle(JsonNode payload) {
        state.touch("whatsapp");
        int created = 0;
        for (JsonNode entry : payload.path("entry")) {
            for (JsonNode change : entry.path("changes")) {
                JsonNode value = change.path("value");
                String line = Json.text(value, "metadata", "display_phone_number");
                Map<String, String> names = new HashMap<>();
                for (JsonNode c : value.path("contacts")) names.put(Json.text(c, "wa_id"), Json.text(c, "profile", "name"));
                for (JsonNode m : value.path("messages")) {
                    String from = Json.text(m, "from");
                    if (from.isEmpty()) continue;
                    Instant at = Instant.ofEpochSecond(m.path("timestamp").asLong(Instant.now().getEpochSecond()));
                    if (conversations.record(new ConversationService.Message(Source.WHATSAPP, "wa:" + from, "WhatsApp",
                            line.isEmpty() ? "WhatsApp Business" : "WhatsApp " + line, at,
                            names.getOrDefault(from, ""), from, "", text(m), false, ""), conversations.chatGap())) {
                        created++;
                    }
                }
            }
        }
        return created;
    }

    static String text(JsonNode m) {
        String type = Json.text(m, "type");
        return switch (type) {
            case "text" -> Json.text(m, "text", "body");
            case "image" -> "[фото] " + Json.text(m, "image", "caption");
            case "document" -> "[файл " + Json.text(m, "document", "filename") + "]";
            case "audio" -> "[голосове повідомлення]";
            case "video" -> "[відео] " + Json.text(m, "video", "caption");
            case "button" -> Json.text(m, "button", "text");
            case "interactive" -> "[відповідь у меню]";
            default -> "[" + type + "]";
        };
    }
}
