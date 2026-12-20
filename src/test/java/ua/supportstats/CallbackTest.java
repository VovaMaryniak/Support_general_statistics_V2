package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.integration.BinotelClient;
import ua.supportstats.integration.BinotelSyncService;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.CallbackService;
import ua.supportstats.service.CallbackService.Outcome;

/** Пропущені дзвінки: без менеджера, з інформацією, чи передзвонили клієнту (вихідні дзвінки Binotel). */
@AutoConfigureMockMvc
class CallbackTest extends IntegrationTestBase {
    static final JsonMapper JSON = JsonMapper.builder().build();
    @Autowired MockMvc mvc;
    @Autowired BinotelSyncService binotel;
    @Autowired InteractionRepository repo;
    @Autowired CallbackService callbacks;

    static JsonNode call(String id, long start, String phone, String disposition, int billsec, String employee) {
        return JSON.readTree("""
                {"generalCallID":"%s","startTime":"%d","callType":"0","externalNumber":"%s",
                 "disposition":"%s","billsec":%d,"employeeData":{"name":"%s"},
                 "pbxNumberData":{"number":"0441234567","name":"Основна"}}
                """.formatted(id, start, phone, disposition, billsec, employee));
    }

    record Fake(List<JsonNode> in, List<JsonNode> out) implements BinotelClient {
        public void incomingCalls(Instant s, Instant e, Consumer<JsonNode> h) { in.forEach(h); }
        public void outgoingCalls(Instant s, Instant e, Consumer<JsonNode> h) { out.forEach(h); }
    }

    @Test
    void missedCallsShowCallbackInsteadOfManager() throws Exception {
        long t = Instant.now().minus(3, ChronoUnit.HOURS).getEpochSecond();
        binotel.sync(new Fake(
                List.of(call("m1", t, "0671111111", "NO ANSWER", 0, "Мар'яна Пропускова"),
                        call("m2", t, "0672222222", "NO ANSWER", 0, "Мар'яна Пропускова"),
                        call("m3", t, "0673333333", "NO ANSWER", 0, "Мар'яна Пропускова"),
                        call("m4", t, "0674444444", "NO ANSWER", 0, "Мар'яна Пропускова"),
                        call("in4", t + 900, "0674444444", "ANSWER", 60, "Олег")),
                List.of(call("o1a", t + 300, "0671111111", "NO ANSWER", 0, "Ірина"),
                        call("o1b", t + 1200, "0671111111", "ANSWER", 120, "Ірина"),
                        call("o2", t + 600, "0672222222", "NO ANSWER", 0, "Ірина"))));

        Interaction out = repo.findBySourceAndExternalId(Source.BINOTEL, "o1b").orElseThrow();
        assertThat(out.getDirection()).isEqualTo(Direction.OUT);
        assertThat(out.isCardMissing()).isFalse();

        var missed = List.of("m1", "m2", "m3", "m4").stream()
                .map(id -> repo.findBySourceAndExternalId(Source.BINOTEL, id).orElseThrow()).toList();
        var cb = callbacks.of(missed);
        assertThat(cb.get(missed.get(0).getId()).outcome()).isEqualTo(Outcome.REACHED);
        assertThat(cb.get(missed.get(0).getId()).attempts()).isEqualTo(2);
        assertThat(cb.get(missed.get(0).getId()).manager()).isEqualTo("Ірина");
        assertThat(cb.get(missed.get(1).getId()).outcome()).isEqualTo(Outcome.TRIED);
        assertThat(cb.get(missed.get(2).getId()).outcome()).isEqualTo(Outcome.NONE);
        assertThat(cb.get(missed.get(3).getId()).outcome()).isEqualTo(Outcome.CLIENT_CALLED);

        mvc.perform(get("/interactions").param("view", "missed").with(user("u").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Мар'яна Пропускова"))))
                .andExpect(content().string(containsString("Передзвонили клієнту")))
                .andExpect(content().string(containsString("Намагались додзвонитись")))
                .andExpect(content().string(containsString("Ще не передзвонювали")))
                .andExpect(content().string(containsString("Клієнт додзвонився сам")));
        mvc.perform(get("/interactions/" + missed.get(0).getId()).with(user("u").roles("USER"))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Мар'яна Пропускова"))))
                .andExpect(content().string(containsString("Передзвонили клієнту")));
    }
}
