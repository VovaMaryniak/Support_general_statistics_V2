package ua.supportstats.integration;

import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.service.ConversationService;
import ua.supportstats.service.SyncRunner;

/**
 * Outlook: кожен ланцюжок листів (conversationId) у «Вхідних» = одне звернення.
 * Листи від співробітників (OUTLOOK_STAFF_DOMAINS, самі скриньки) нових звернень не створюють.
 */
@Service
public class OutlookSyncService {
    private final SyncRunner runner;
    private final ConversationService conversations;
    private final AppProperties props;
    private final RestClient.Builder restBuilder;

    public OutlookSyncService(SyncRunner runner, ConversationService conversations, AppProperties props,
                              RestClient.Builder restBuilder) {
        this.runner = runner;
        this.conversations = conversations;
        this.props = props;
        this.restBuilder = restBuilder;
    }

    public SyncLog sync() {
        return sync(null);
    }

    public SyncLog sync(OutlookClient client) {
        return runner.run(Source.OUTLOOK, (start, end, entry) -> {
            OutlookClient c = client != null ? client : new RestOutlookClient(restBuilder.clone(), props.outlook());
            for (String mailbox : props.outlook().mailboxes()) {
                if (mailbox.isBlank()) continue;
                c.inboxMessages(mailbox, start, m -> entry.countCreated(handle(mailbox.strip(), m)));
            }
        });
    }

    boolean handle(String mailbox, JsonNode m) {
        String conv = Json.text(m, "conversationId");
        if (conv.isEmpty()) conv = Json.text(m, "id");
        String email = Json.text(m, "from", "emailAddress", "address");
        String name = Json.text(m, "from", "emailAddress", "name");
        if (name.isEmpty()) name = email;
        Instant at = Instant.parse(Json.text(m, "receivedDateTime"));
        boolean staff = props.outlook().isStaff(email);
        String sender = staff || name.equals(email) || email.isEmpty() ? name : name + " <" + email + ">";
        return conversations.record(new ConversationService.Message(Source.OUTLOOK, "mail:" + conv, "Пошта (Outlook)",
                mailbox, at, sender, "", Json.text(m, "subject"), Json.text(m, "bodyPreview"), staff,
                Json.text(m, "webLink")), null);
    }
}
