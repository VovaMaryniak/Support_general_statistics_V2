package ua.supportstats.integration;

import tools.jackson.databind.JsonNode;

/** Безпечне читання полів JSON (відсутні поля -> порожній рядок). */
final class Json {
    private Json() {
    }

    static String text(JsonNode node, String... path) {
        JsonNode cur = node;
        for (String p : path) {
            if (cur == null || cur.isNull() || cur.isMissingNode()) return "";
            cur = cur.path(p);
        }
        if (cur == null || cur.isNull() || cur.isMissingNode() || cur.isContainer()) return "";
        return cur.asString();
    }
}
