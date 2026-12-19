package ua.supportstats.integration;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.function.Consumer;

import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import ua.supportstats.config.AppProperties;
import ua.supportstats.service.Retry;

/**
 * Microsoft Graph з потоком client credentials. Додаток у Microsoft Entra ID потребує
 * Application-дозволу Mail.Read (бажано обмеженого політикою доступу лише до потрібних скриньок).
 */
public class RestOutlookClient implements OutlookClient {
    private static final String SELECT = "id,conversationId,subject,from,receivedDateTime,bodyPreview,webLink";

    private final RestClient http;
    private final AppProperties.Outlook cfg;
    private String token;
    private Instant tokenUntil = Instant.EPOCH;

    public RestOutlookClient(RestClient.Builder builder, AppProperties.Outlook cfg) {
        if (cfg.tenantId().isBlank() || cfg.clientId().isBlank() || cfg.clientSecret().isBlank()) {
            throw new IllegalStateException("Не задано OUTLOOK_TENANT_ID, OUTLOOK_CLIENT_ID або OUTLOOK_CLIENT_SECRET");
        }
        if (cfg.mailboxes().isEmpty()) throw new IllegalStateException("Не задано OUTLOOK_MAILBOXES");
        this.cfg = cfg;
        this.http = builder.build();
    }

    @Override
    public void inboxMessages(String mailbox, Instant since, Consumer<JsonNode> handler) throws Exception {
        String url = cfg.graphUrl() + "/users/" + mailbox.strip() + "/mailFolders/inbox/messages"
                + "?$select=" + SELECT + "&$orderby=receivedDateTime asc&$top=50"
                + "&$filter=receivedDateTime ge " + since.truncatedTo(ChronoUnit.SECONDS);
        for (int page = 0; url != null && page < 200; page++) {
            final String u = url;
            String bearer = token();
            JsonNode data = Retry.call(() -> http.get().uri(java.net.URI.create(u.replace(" ", "%20")))
                    .header("Authorization", "Bearer " + bearer).retrieve().body(JsonNode.class));
            data.path("value").forEach(handler);
            String next = Json.text(data, "@odata.nextLink");
            url = next.isEmpty() ? null : next;
        }
    }

    private synchronized String token() throws Exception {
        if (token != null && Instant.now().isBefore(tokenUntil)) return token;
        var form = new LinkedMultiValueMap<String, String>();
        form.add("client_id", cfg.clientId());
        form.add("client_secret", cfg.clientSecret());
        form.add("scope", "https://graph.microsoft.com/.default");
        form.add("grant_type", "client_credentials");
        JsonNode t = Retry.call(() -> http.post().uri(cfg.loginUrl() + "/" + cfg.tenantId() + "/oauth2/v2.0/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class));
        token = Json.text(t, "access_token");
        if (token.isEmpty()) throw new IllegalStateException("Outlook: не вдалося отримати токен доступу");
        tokenUntil = Instant.now().plusSeconds(Math.max(60, t.path("expires_in").asLong(3600) - 120));
        return token;
    }
}
