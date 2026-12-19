package ua.supportstats.integration;

import tools.jackson.databind.JsonNode;

/** Telegram Bot API: отримання оновлень. */
public interface TelegramClient {
    /** Повертає масив update-об'єктів, починаючи з offset (getUpdates). */
    JsonNode getUpdates(long offset) throws Exception;
}
