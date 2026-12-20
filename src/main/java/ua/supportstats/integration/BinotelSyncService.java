package ua.supportstats.integration;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.SyncRunner;

@Service
public class BinotelSyncService {
    private static final Logger log = LoggerFactory.getLogger(BinotelSyncService.class);

    private final SyncRunner runner;
    private final InteractionService interactions;
    private final AppProperties props;
    private final RestClient.Builder restBuilder;

    public BinotelSyncService(SyncRunner runner, InteractionService interactions, AppProperties props,
                              RestClient.Builder restBuilder) {
        this.runner = runner;
        this.interactions = interactions;
        this.props = props;
        this.restBuilder = restBuilder;
    }

    public SyncLog sync() {
        return sync(null);
    }

    public SyncLog sync(BinotelClient client) {
        return runner.run(Source.BINOTEL, (start, end, entry) -> {
            BinotelClient c = client != null ? client : new RestBinotelClient(restBuilder.clone(), props.binotel());
            c.incomingCalls(start, end, call -> save(call, entry, false));
            c.outgoingCalls(start, end, call -> save(call, entry, true));
        });
    }

    private void save(JsonNode call, SyncLog entry, boolean outgoing) {
        String id = Json.text(call, "generalCallID");
        if (id.isEmpty()) id = Json.text(call, "callID");
        if (id.isEmpty()) {
            log.warn("Binotel: дзвінок без ID пропущено: {}", call);
            return;
        }
        String disposition = Json.text(call, "disposition").toUpperCase();
        int billsec = call.path("billsec").asInt(0);
        boolean answered = "ANSWER".equals(disposition) && billsec > 0;
        String line = Json.text(call, "pbxNumberData", "name");
        if (line.isEmpty()) line = Json.text(call, "pbxNumberData", "number");
        String customerName = Json.text(call, "customerData", "name");
        Instant startedAt = Instant.ofEpochSecond(call.path("startTime").asLong());
        final String chat = line;

        var result = interactions.upsert(Source.BINOTEL, id, startedAt, it -> {
            it.setChannel("Телефон (Binotel)");
            it.setChatId(chat);
            it.setDirection(outgoing || "1".equals(Json.text(call, "callType")) ? Direction.OUT : Direction.IN);
            it.setCustomerPhone(Json.text(call, "externalNumber"));
            it.setManager(Json.text(call, "employeeData", "name"));
            it.setStatus(answered ? CallStatus.ANSWERED : CallStatus.MISSED);
            it.setDurationSec(billsec);
        }, it -> {
            if (!customerName.isEmpty()) it.setCustomerName(customerName);
        }, true);
        entry.countCreated(result.created());
    }
}
