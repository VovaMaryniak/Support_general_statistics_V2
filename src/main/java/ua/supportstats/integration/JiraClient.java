package ua.supportstats.integration;

import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;

public interface JiraClient {
    /** Викликає handler для кожної задачі, що відповідає JQL (з урахуванням пагінації). */
    void search(String jql, Consumer<JsonNode> handler) throws Exception;
}
