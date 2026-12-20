package ua.supportstats.integration;

import java.time.Instant;
import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;

public interface BinotelClient {
    void incomingCalls(Instant start, Instant end, Consumer<JsonNode> handler) throws Exception;

    /** Вихідні дзвінки — потрібні, щоб бачити, чи передзвонювали клієнтам після пропущених. */
    default void outgoingCalls(Instant start, Instant end, Consumer<JsonNode> handler) throws Exception {
    }
}
