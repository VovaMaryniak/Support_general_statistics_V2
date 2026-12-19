package ua.supportstats.integration;

import java.time.Instant;
import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;

public interface BinotelClient {
    void incomingCalls(Instant start, Instant end, Consumer<JsonNode> handler) throws Exception;
}
