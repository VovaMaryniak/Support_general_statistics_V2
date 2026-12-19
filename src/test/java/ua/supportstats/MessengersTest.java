package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.integration.OutlookClient;
import ua.supportstats.integration.OutlookSyncService;
import ua.supportstats.integration.TelegramClient;
import ua.supportstats.integration.TelegramSyncService;
import ua.supportstats.integration.WebhookSignatures;
import ua.supportstats.repo.InteractionRepository;

@AutoConfigureMockMvc
class MessengersTest extends IntegrationTestBase {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final long T0 = 1766131200L; // 2025-12-19 08:00 UTC

    @Autowired MockMvc mvc;
    @Autowired InteractionRepository repo;
    @Autowired TelegramSyncService telegram;
    @Autowired OutlookSyncService outlook;

    List<Interaction> of(Source s) {
        return repo.findAll().stream().filter(i -> i.getSource() == s)
                .sorted(java.util.Comparator.comparing(Interaction::getCreatedAt)).toList();
    }

    static String tgMsg(long updateId, long date, String username, String first, String text) {
        return """
                {"update_id":%d,"message":{"message_id":%d,"date":%d,
                 "chat":{"id":-100500,"type":"supergroup","title":"Лікарня №1 — підтримка","username":"clinic1"},
                 "from":{"id":%d,"is_bot":false,"first_name":"%s","username":"%s"},"text":"%s"}}
                """.formatted(updateId, updateId, date, updateId, first, username, text);
    }

    @Test
    void telegramGroupsMessagesIntoConversations() {
        List<String> updates = List.of(
                tgMsg(1, T0, "ivan", "Іван", "Не працює друк"),
                tgMsg(2, T0 + 60, "olena_support", "Олена", "Дивимось"),
                tgMsg(3, T0 + 120, "ivan", "Іван", "Дякую"),
                tgMsg(4, T0 + 13 * 3600, "ivan", "Іван", "Нове питання"),       // після паузи 13 год
                "{\"update_id\":5,\"message\":{\"message_id\":5,\"date\":" + (T0 + 13 * 3600 + 5)
                        + ",\"chat\":{\"id\":-100500,\"type\":\"supergroup\",\"title\":\"x\"},\"from\":{\"id\":9,\"is_bot\":true}}}");
        List<Long> offsets = new ArrayList<>();
        TelegramClient fake = offset -> {
            offsets.add(offset);
            return JSON.readTree(offset == 0 ? "[" + String.join(",", updates) + "]" : "[]");
        };
        SyncLog log = telegram.sync(fake);
        assertThat(log.getStatus()).isEqualTo(SyncLog.Status.SUCCESS);
        assertThat(log.getCreatedCount()).isEqualTo(2);
        var list = of(Source.TELEGRAM);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).getChatId()).isEqualTo("Лікарня №1 — підтримка");
        assertThat(list.get(0).getCustomerName()).isEqualTo("Іван");
        assertThat(list.get(0).getManager()).isEqualTo("Олена");
        assertThat(list.get(0).getRawText()).contains("Не працює друк").contains("Дякую").doesNotContain("Дивимось");
        assertThat(list.get(0).getUrl()).isEqualTo("https://t.me/clinic1/1");
        assertThat(offsets).containsExactly(0L, 6L);

        // Повторний запуск продовжує з offset 6 і нічого не дублює
        offsets.clear();
        telegram.sync(fake);
        assertThat(offsets).containsExactly(6L);
        assertThat(of(Source.TELEGRAM)).hasSize(2);
    }

    @Test
    void outlookThreadIsOneInteraction() {
        String base = Instant.now().minusSeconds(3600).toString();
        String later = Instant.now().minusSeconds(600).toString();
        List<JsonNode> mails = List.of(
                JSON.readTree("""
                        {"id":"m1","conversationId":"conv-1","subject":"Не формується звіт","receivedDateTime":"%s",
                         "from":{"emailAddress":{"name":"Петро Коваль","address":"petro@clinic.ua"}},"bodyPreview":"Добрий день","webLink":"https://outlook/1"}
                        """.formatted(base)),
                JSON.readTree("""
                        {"id":"m2","conversationId":"conv-1","subject":"RE: Не формується звіт","receivedDateTime":"%s",
                         "from":{"emailAddress":{"name":"Олена","address":"olena@firma.ua"}},"bodyPreview":"Перевіряємо"}
                        """.formatted(later)),
                JSON.readTree("""
                        {"id":"m3","conversationId":"conv-2","subject":"Внутрішнє","receivedDateTime":"%s",
                         "from":{"emailAddress":{"name":"Колега","address":"kolega@firma.ua"}},"bodyPreview":"..."}
                        """.formatted(later)));
        OutlookClient fake = (mailbox, since, h) -> mails.forEach(h);
        SyncLog log = outlook.sync(fake);
        assertThat(log.getStatus()).isEqualTo(SyncLog.Status.SUCCESS);
        var list = of(Source.OUTLOOK);
        assertThat(list).hasSize(1);
        Interaction it = list.getFirst();
        assertThat(it.getChatId()).isEqualTo("support@firma.ua");
        assertThat(it.getCustomerName()).isEqualTo("Петро Коваль <petro@clinic.ua>");
        assertThat(it.getManager()).isEqualTo("Олена");
        assertThat(it.getRawText()).startsWith("Тема: Не формується звіт").contains("Добрий день");
        outlook.sync(fake); // перекриття вікна не дублює
        assertThat(of(Source.OUTLOOK)).hasSize(1);
        assertThat(of(Source.OUTLOOK).getFirst().getRawText()).isEqualTo(it.getRawText());
    }

    @Test
    void viberWebhookRequiresValidSignature() throws Exception {
        String body = """
                {"event":"message","timestamp":%d000,"message_token":1,
                 "sender":{"id":"abc123==","name":"Марія"},"message":{"type":"text","text":"Як змінити пароль?"}}
                """.formatted(T0);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        mvc.perform(post("/webhooks/viber").contentType(MediaType.APPLICATION_JSON).content(bytes)
                .header("X-Viber-Content-Signature", "deadbeef")).andExpect(status().isForbidden());
        assertThat(of(Source.VIBER)).isEmpty();

        mvc.perform(post("/webhooks/viber").contentType(MediaType.APPLICATION_JSON).content(bytes)
                .header("X-Viber-Content-Signature", WebhookSignatures.hmacHex("viber-test-token", bytes)))
                .andExpect(status().isOk());
        var list = of(Source.VIBER);
        assertThat(list).hasSize(1);
        assertThat(list.getFirst().getCustomerName()).isEqualTo("Марія");
        assertThat(list.getFirst().getRawText()).isEqualTo("Як змінити пароль?");
    }

    @Test
    void whatsappVerificationAndMessages() throws Exception {
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "subscribe").param("hub.verify_token", "wa-verify")
                .param("hub.challenge", "12345")).andExpect(status().isOk()).andExpect(content().string("12345"));
        mvc.perform(get("/webhooks/whatsapp").param("hub.mode", "subscribe").param("hub.verify_token", "wrong")
                .param("hub.challenge", "12345")).andExpect(status().isForbidden());

        String body = """
                {"object":"whatsapp_business_account","entry":[{"changes":[{"field":"messages","value":{
                  "metadata":{"display_phone_number":"380441112233"},
                  "contacts":[{"wa_id":"380671234567","profile":{"name":"Оксана"}}],
                  "messages":[{"from":"380671234567","id":"w1","timestamp":"%d","type":"text","text":{"body":"Добрий день!"}},
                              {"from":"380671234567","id":"w2","timestamp":"%d","type":"image","image":{"caption":"скрін"}}]}}]}]}
                """.formatted(T0, T0 + 30);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        mvc.perform(post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON).content(bytes)
                .header("X-Hub-Signature-256", "sha256=00")).andExpect(status().isForbidden());
        mvc.perform(post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON).content(bytes)
                .header("X-Hub-Signature-256", "sha256=" + WebhookSignatures.hmacHex("wa-secret", bytes)))
                .andExpect(status().isOk());
        var list = of(Source.WHATSAPP);
        assertThat(list).hasSize(1);
        assertThat(list.getFirst().getCustomerPhone()).isEqualTo("380671234567");
        assertThat(list.getFirst().getCustomerName()).isEqualTo("Оксана");
        assertThat(list.getFirst().getRawText()).contains("Добрий день!").contains("[фото] скрін");

        // Сторінка синхронізації показує всі джерела й останню подію вебхука
        mvc.perform(get("/sync").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("WhatsApp")))
                .andExpect(content().string(containsString("Telegram")))
                .andExpect(content().string(containsString("/webhooks/viber")))
                .andExpect(content().string(containsString("OUTLOOK_CLIENT_SECRET")));
    }
}
