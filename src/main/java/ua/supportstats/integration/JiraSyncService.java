package ua.supportstats.integration;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.SyncRunner;

@Service
public class JiraSyncService {
    private static final Logger log = LoggerFactory.getLogger(JiraSyncService.class);
    private static final DateTimeFormatter JIRA_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSZ");
    private static final Set<String> BLOCKS = Set.of("paragraph", "heading", "listItem", "codeBlock", "blockquote", "hardBreak");

    private final SyncRunner runner;
    private final InteractionService interactions;
    private final AppProperties props;
    private final RestClient.Builder restBuilder;

    public JiraSyncService(SyncRunner runner, InteractionService interactions, AppProperties props,
                           RestClient.Builder restBuilder) {
        this.runner = runner;
        this.interactions = interactions;
        this.props = props;
        this.restBuilder = restBuilder;
    }

    public SyncLog sync() {
        return sync(null);
    }

    /** client == null -> справжній REST-клієнт з налаштувань. */
    public SyncLog sync(JiraClient client) {
        AppProperties.Jira cfg = props.jira();
        return runner.run(Source.JIRA, (start, end, entry) -> {
            JiraClient c = client != null ? client : new RestJiraClient(restBuilder.clone(), cfg);
            long minutesBack = Math.max(1, (long) Math.ceil(Duration.between(start, Instant.now()).toSeconds() / 60.0));
            String jql = buildJql(cfg.projects(), minutesBack, cfg.extraJql());
            log.info("Jira JQL: {}", jql);
            c.search(jql, issue -> save(issue, cfg.normalizedBaseUrl(), entry));
        });
    }

    private void save(JsonNode issue, String baseUrl, SyncLog entry) {
        String key = Json.text(issue, "key");
        JsonNode f = issue.path("fields");
        JsonNode description = f.path("description");
        String raw = description.isContainer() ? adfToText(description) : Json.text(f, "description");
        var result = interactions.upsert(Source.JIRA, key, parseJiraTimestamp(Json.text(f, "created")), it -> {
            it.setChannel("Jira Service Management");
            it.setChatId(Json.text(f, "project", "key"));
            it.setCustomerName(Json.text(f, "reporter", "displayName"));
            String assignee = Json.text(f, "assignee", "displayName");
            if (!assignee.isEmpty()) it.setManager(assignee); // без виконавця лишаємо призначеного в програмі
            it.setQuestion(Json.text(f, "summary"));
            it.setStatus(Json.text(f, "status", "name"));
            it.setUrl(baseUrl + "/browse/" + key);
            it.setRawText(raw.strip());
            // кінець «розмови» по заявці: вирішення, інакше останнє оновлення — для середньої тривалості
            String end = Json.text(f, "resolutiondate");
            if (end.isEmpty()) end = Json.text(f, "updated");
            if (!end.isEmpty()) {
                try {
                    it.setLastMessageAt(parseJiraTimestamp(end));
                } catch (RuntimeException ignored) {
                }
            }
        });
        entry.countCreated(result.created());
    }

    /** Відносний час (-Nm) не залежить від часового поясу користувача Jira. */
    static String buildJql(List<String> projects, long minutesBack, String extra) {
        StringBuilder sb = new StringBuilder();
        List<String> keys = projects == null ? List.of() : projects.stream().filter(p -> !p.isBlank()).toList();
        if (!keys.isEmpty()) {
            sb.append("project in (")
                    .append(keys.stream().map(k -> "\"" + k.strip() + "\"").collect(Collectors.joining(", ")))
                    .append(") AND ");
        }
        sb.append("updated >= -").append(Math.max(1, minutesBack)).append("m");
        if (extra != null && !extra.isBlank()) sb.append(" AND (").append(extra).append(")");
        return sb.append(" ORDER BY updated ASC").toString();
    }

    static Instant parseJiraTimestamp(String value) {
        return OffsetDateTime.parse(value, JIRA_TS).toInstant();
    }

    /** Atlassian Document Format (Cloud, API v3) -> простий текст. */
    static String adfToText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return "";
        if (node.isString()) return node.asString();
        StringBuilder sb = new StringBuilder();
        if (node.isArray()) {
            node.forEach(n -> sb.append(adfToText(n)));
            return sb.toString();
        }
        sb.append(Json.text(node, "text"));
        sb.append(adfToText(node.path("content")));
        if (BLOCKS.contains(Json.text(node, "type"))) sb.append('\n');
        return sb.toString();
    }
}
