package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.integration.BinotelClient;
import ua.supportstats.integration.BinotelSyncService;
import ua.supportstats.integration.JiraClient;
import ua.supportstats.integration.JiraSyncService;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.repo.SyncLogRepository;
import ua.supportstats.service.Filters;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.StatsService;

class SyncAndStatsTest extends IntegrationTestBase {
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired JiraSyncService jira;
    @Autowired BinotelSyncService binotel;
    @Autowired InteractionRepository repo;
    @Autowired SyncLogRepository logs;
    @Autowired InteractionService interactions;
    @Autowired StatsService stats;

    static JsonNode jiraIssue(String key, String summary) {
        return JSON.readTree("""
                {"key":"%s","fields":{"summary":"%s","created":"2026-12-18T10:15:30.000+0200",
                 "status":{"name":"Відкрито"},"reporter":{"displayName":"Клієнт"},"assignee":{"displayName":"Олена"},
                 "project":{"key":"SD"},
                 "description":{"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"Опис"}]}]}}}
                """.formatted(key, summary));
    }

    static JsonNode call(String id, String disposition, int billsec) {
        return JSON.readTree("""
                {"generalCallID":"%s","startTime":"1766131200","callType":"0","externalNumber":"0671234567",
                 "disposition":"%s","billsec":%d,"employeeData":{"name":"Андрій"},
                 "pbxNumberData":{"number":"0441234567","name":"Основна"}}
                """.formatted(id, disposition, billsec));
    }

    record FakeJira(List<JsonNode> items, StringBuilder jql) implements JiraClient {
        public void search(String q, Consumer<JsonNode> h) {
            jql.append(q);
            items.forEach(h);
        }
    }

    record FakeBinotel(List<JsonNode> items) implements BinotelClient {
        public void incomingCalls(Instant s, Instant e, Consumer<JsonNode> h) {
            items.forEach(h);
        }
    }

    @Test
    void jiraSyncTwiceCreatesNoDuplicates() {
        StringBuilder jql = new StringBuilder();
        SyncLog first = jira.sync(new FakeJira(List.of(jiraIssue("SD-1", "Не друкує"), jiraIssue("SD-2", "Оплата")), jql));
        assertThat(first.getStatus()).isEqualTo(SyncLog.Status.SUCCESS);
        assertThat(first.getCreatedCount()).isEqualTo(2);
        assertThat(jql.toString()).contains("updated >= -").contains("ORDER BY updated ASC");

        SyncLog second = jira.sync(new FakeJira(List.of(jiraIssue("SD-1", "Оновлено")), new StringBuilder()));
        assertThat(second.getCreatedCount()).isZero();
        assertThat(second.getUpdatedCount()).isEqualTo(1);
        assertThat(repo.count()).isEqualTo(2);

        Interaction it = repo.findBySourceAndExternalId(Source.JIRA, "SD-1").orElseThrow();
        assertThat(it.getQuestion()).isEqualTo("Оновлено");
        assertThat(it.getRawText()).isEqualTo("Опис");
        assertThat(it.getCreatedAt()).isEqualTo(Instant.parse("2026-12-18T08:15:30Z"));
    }

    @Test
    void incrementalWindowStartsFromLastSuccess() {
        jira.sync(new FakeJira(List.of(), new StringBuilder()));
        SyncLog last = logs.findAll().get(0);
        StringBuilder jql = new StringBuilder();
        jira.sync(new FakeJira(List.of(), jql));
        // друга синхронізація дивиться назад лише на перекриття (5 хв), а не на 30 днів
        int minutes = Integer.parseInt(jql.toString().replaceAll(".*updated >= -(\\d+)m.*", "$1"));
        assertThat(minutes).isBetween(5, 7);
        assertThat(last.getStatus()).isEqualTo(SyncLog.Status.SUCCESS);
    }

    @Test
    void errorIsWrittenToSyncLog() {
        SyncLog log = jira.sync((q, h) -> { throw new IllegalStateException("401 Unauthorized"); });
        assertThat(log.getStatus()).isEqualTo(SyncLog.Status.ERROR);
        assertThat(log.getError()).contains("401");
    }

    @Test
    void binotelSyncKeepsManualFieldsAndAutofillsCustomer() {
        Interaction prev = new Interaction(Source.EXCEL, "x", Instant.parse("2026-12-01T10:00:00Z"));
        prev.setCustomerPhone("380671234567");
        prev.setCustomerName("Іван");
        prev.setCustomerOrg("Кафе");
        prev.setCustomerPosition("Адмін");
        repo.save(prev);

        var calls = new FakeBinotel(List.of(call("100", "ANSWER", 60), call("101", "NO ANSWER", 0)));
        binotel.sync(calls);
        Interaction answered = repo.findBySourceAndExternalId(Source.BINOTEL, "100").orElseThrow();
        assertThat(answered.getCustomerPhone()).isEqualTo("380671234567");
        assertThat(answered.getCustomerName()).isEqualTo("Іван");
        assertThat(answered.getCustomerOrg()).isEqualTo("Кафе");
        assertThat(answered.isCardMissing()).isTrue();

        answered.setQuestion("Як налаштувати знижки?");
        repo.save(answered);
        binotel.sync(calls);

        assertThat(repo.count()).isEqualTo(3);
        assertThat(repo.findBySourceAndExternalId(Source.BINOTEL, "100").orElseThrow().getQuestion())
                .isEqualTo("Як налаштувати знижки?");
        assertThat(repo.findBySourceAndExternalId(Source.BINOTEL, "101").orElseThrow().getStatus())
                .isEqualTo(CallStatus.MISSED);
    }

    @Test
    void countingRules() {
        Instant now = Instant.now();
        interactions.upsert(Source.BINOTEL, "1", now, it -> it.setStatus(CallStatus.ANSWERED));
        interactions.upsert(Source.BINOTEL, "2", now, it -> it.setStatus(CallStatus.MISSED));
        interactions.upsert(Source.BINOTEL, "3", now, it -> {
            it.setStatus(CallStatus.ANSWERED);
            it.setDirection(ua.supportstats.domain.Direction.OUT);
        });
        interactions.upsert(Source.JIRA, "SD-1", now, it -> it.setChannel("Jira Service Management"));

        LocalDate today = LocalDate.now(ZoneId.of("Europe/Kyiv"));
        var s = stats.compute(Filters.of(Map.of("from", today.toString(), "to", today.toString()), ZoneId.of("Europe/Kyiv")));
        assertThat(s.total()).isEqualTo(2);
        assertThat(s.missed()).isEqualTo(1);
        assertThat(s.withoutCard()).isEqualTo(1);
        assertThat(s.bySource()).hasSize(2);
        assertThat(s.daily().stream().mapToLong(x -> x.data().stream().mapToLong(Long::longValue).sum()).sum()).isEqualTo(2);
    }

    @Test
    void overviewSplitsSourcesByRule() {
        Instant now = Instant.now();
        interactions.upsert(Source.BINOTEL, "c1", now, it -> { it.setStatus(CallStatus.ANSWERED); it.setManager("Олеся"); });
        interactions.upsert(Source.OUTLOOK, "m1", now, it -> it.setManager("Катерина"));
        interactions.upsert(Source.JIRA, "SD-7", now, it -> it.setManager("Катерина"));
        interactions.upsert(Source.VIBER, "v1", now, it -> { it.setManager("Олеся"); it.setChatId("bot"); });
        interactions.upsert(Source.WHATSAPP, "w1", now, it -> it.setChatId("380501112233"));
        interactions.upsert(Source.WHATSAPP, "w2", now, it -> it.setChatId("380501112244"));
        interactions.upsert(Source.EXCEL, "x1", now, it -> it.setManager("Олеся"));

        LocalDate today = LocalDate.now(ZoneId.of("Europe/Kyiv"));
        var s = stats.compute(Filters.of(Map.of("from", today.toString(), "to", today.toString()), ZoneId.of("Europe/Kyiv")));
        assertThat(s.total()).isEqualTo(6); // «Дзвінки (Excel)» не рахуються
        assertThat(s.bySource()).extracting(StatsService.Row::sub).doesNotContain("EXCEL");
        // «За менеджером» — лише дзвінки Binotel
        assertThat(s.byManager()).singleElement().satisfies(r -> { assertThat(r.label()).isEqualTo("Олеся"); assertThat(r.n()).isEqualTo(1); });
        // Outlook і Jira — за відповідальним
        assertThat(s.responsible()).singleElement().satisfies(r -> {
            assertThat(r.label()).isEqualTo("Катерина");
            assertThat(r.outlook()).isEqualTo(1);
            assertThat(r.jira()).isEqualTo(1);
        });
        // Чати — загально, WhatsApp одним рядком
        assertThat(s.chatsTotal()).isEqualTo(3);
        assertThat(s.chats()).filteredOn(c -> c.source().equals("WHATSAPP")).singleElement()
                .satisfies(c -> { assertThat(c.n()).isEqualTo(2); assertThat(c.chats()).isEqualTo(2); });
        assertThat(s.byChannelChat()).filteredOn(r -> r.extra().equals("WhatsApp")).hasSize(1);
    }

    @Test
    void oldSyncLogIsCleanedButLastSuccessKept() {
        String ins = "INSERT INTO sync_log (source, started_at, status, window_end) VALUES (?, now() - (? || ' days')::interval, ?, now() - (? || ' days')::interval)";
        jdbc.update(ins, "JIRA", "20", "SUCCESS", "20");   // остання успішна Jira — лишається
        jdbc.update(ins, "JIRA", "25", "SUCCESS", "25");   // стара — видаляється
        jdbc.update(ins, "JIRA", "21", "ERROR", "21");     // стара помилка — видаляється
        jdbc.update(ins, "BINOTEL", "1", "SUCCESS", "1");  // свіжа — лишається
        int n = logs.deleteOlderThan(Instant.now().minus(java.time.Duration.ofDays(7)));
        assertThat(n).isEqualTo(2);
        assertThat(logs.count()).isEqualTo(2);
    }
}
