package ua.supportstats.integration;

import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.service.ConversationService;
import ua.supportstats.service.IntegrationState;
import ua.supportstats.service.SyncRunner;

/**
 * Telegram: бот доданий у чати підтримки (групи із закладами) та приймає особисті повідомлення.
 * Повідомлення співробітників (TELEGRAM_STAFF_USERNAMES) не відкривають нове звернення,
 * а підставляють менеджера в поточну розмову.
 */
@Service
public class TelegramSyncService {
    static final String OFFSET = "telegram:offset";

    private final SyncRunner runner;
    private final ConversationService conversations;
    private final IntegrationState state;
    private final AppProperties props;
    private final RestClient.Builder restBuilder;

    public TelegramSyncService(SyncRunner runner, ConversationService conversations, IntegrationState state,
                               AppProperties props, RestClient.Builder restBuilder) {
        this.runner = runner;
        this.conversations = conversations;
        this.state = state;
        this.props = props;
        this.restBuilder = restBuilder;
    }

    public SyncLog sync() {
        return sync(null);
    }

    public SyncLog sync(TelegramClient client) {
        return runner.run(Source.TELEGRAM, (start, end, entry) -> {
            TelegramClient c = client != null ? client : new RestTelegramClient(restBuilder.clone(), props.telegram());
            long offset = state.get(OFFSET).map(Long::parseLong).orElse(0L);
            for (int page = 0; page < 50; page++) {
                JsonNode updates = c.getUpdates(offset);
                if (updates == null || updates.isEmpty()) break;
                for (JsonNode u : updates) {
                    offset = Math.max(offset, u.path("update_id").asLong() + 1);
                    JsonNode msg = u.path("message");
                    if (!msg.isMissingNode() && handle(msg)) entry.countCreated(true);
                }
                state.put(OFFSET, Long.toString(offset)); // підтверджуємо оброблені оновлення
            }
        });
    }

    /** @return true, якщо створено нове звернення */
    boolean handle(JsonNode msg) {
        JsonNode from = msg.path("from");
        if (from.path("is_bot").asBoolean(false)) return false;
        JsonNode chat = msg.path("chat");
        String chatType = Json.text(chat, "type");
        if ("channel".equals(chatType)) return false;

        String name = (Json.text(from, "first_name") + " " + Json.text(from, "last_name")).strip();
        if (name.isEmpty()) name = Json.text(from, "username");
        boolean staff = props.telegram().isStaff(Json.text(from, "username"));
        boolean privateChat = "private".equals(chatType);
        String title = privateChat ? "Особисті повідомлення боту" : Json.text(chat, "title");
        String username = Json.text(chat, "username");
        String url = !privateChat && !username.isEmpty() ? "https://t.me/" + username + "/" + Json.text(msg, "message_id") : "";
        String phone = Json.text(msg, "contact", "phone_number");

        return conversations.record(new ConversationService.Message(Source.TELEGRAM, "tg:" + Json.text(chat, "id"),
                "Telegram", title, Instant.ofEpochSecond(msg.path("date").asLong()), name, phone, "",
                text(msg), staff, url), conversations.chatGap());
    }

    static String text(JsonNode msg) {
        String t = Json.text(msg, "text");
        if (t.isEmpty()) t = Json.text(msg, "caption");
        if (!t.isEmpty()) return t;
        if (msg.has("photo")) return "[фото]";
        if (msg.has("voice")) return "[голосове повідомлення]";
        if (msg.has("video")) return "[відео]";
        if (msg.has("document")) return "[файл " + Json.text(msg, "document", "file_name") + "]";
        if (msg.has("contact")) return "[контакт " + Json.text(msg, "contact", "phone_number") + "]";
        if (msg.has("sticker")) return "[стікер]";
        return "";
    }
}
