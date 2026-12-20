package ua.supportstats.integration;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Consumer;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.service.Retry;

/**
 * Jira REST API.
 * Cloud:       GET /rest/api/3/search/jql (пагінація nextPageToken), Basic auth email + API token.
 * Data Center: GET /rest/api/2/search      (пагінація startAt),       Bearer Personal Access Token.
 */
public class RestJiraClient implements JiraClient {
    static final String FIELDS = "summary,created,updated,resolutiondate,status,reporter,assignee,issuetype,project,description";
    static final int PAGE_SIZE = 100;

    private final RestClient http;
    private final boolean cloud;

    public RestJiraClient(RestClient.Builder builder, AppProperties.Jira cfg) {
        if (cfg.baseUrl().isBlank() || cfg.apiToken().isBlank()) {
            throw new IllegalStateException("Не задано JIRA_BASE_URL або JIRA_API_TOKEN");
        }
        this.cloud = cfg.isCloud();
        String auth;
        if (cloud) {
            if (cfg.email().isBlank()) throw new IllegalStateException("Для Jira Cloud потрібен JIRA_EMAIL");
            auth = "Basic " + Base64.getEncoder().encodeToString(
                    (cfg.email() + ":" + cfg.apiToken()).getBytes(StandardCharsets.UTF_8));
        } else {
            auth = "Bearer " + cfg.apiToken();
        }
        this.http = builder.baseUrl(cfg.normalizedBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, auth)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public void search(String jql, Consumer<JsonNode> handler) throws Exception {
        if (cloud) {
            String token = null;
            while (true) {
                final String t = token;
                JsonNode page = Retry.call(() -> http.get().uri(u -> {
                    u.path("/rest/api/3/search/jql").queryParam("jql", "{jql}")
                            .queryParam("fields", FIELDS).queryParam("maxResults", PAGE_SIZE);
                    if (t != null) u.queryParam("nextPageToken", "{token}");
                    return t != null ? u.build(jql, t) : u.build(jql);
                }).retrieve().body(JsonNode.class));
                page.path("issues").forEach(handler);
                token = Json.text(page, "nextPageToken");
                if (page.path("isLast").asBoolean(true) || token.isEmpty()) break;
            }
        } else {
            int start = 0;
            while (true) {
                final int s = start;
                JsonNode page = Retry.call(() -> http.get().uri(u -> u.path("/rest/api/2/search")
                        .queryParam("jql", "{jql}").queryParam("fields", FIELDS)
                        .queryParam("maxResults", PAGE_SIZE).queryParam("startAt", s)
                        .build(jql)).retrieve().body(JsonNode.class));
                JsonNode issues = page.path("issues");
                issues.forEach(handler);
                start += issues.size();
                if (issues.isEmpty() || start >= page.path("total").asInt(0)) break;
            }
        }
    }
}
