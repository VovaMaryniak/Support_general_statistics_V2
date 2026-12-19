package ua.supportstats.integration;

import java.time.Instant;
import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;

/** Microsoft Graph: листи у «Вхідних» скриньки, отримані після since (за зростанням часу). */
public interface OutlookClient {
    void inboxMessages(String mailbox, Instant since, Consumer<JsonNode> handler) throws Exception;
}
