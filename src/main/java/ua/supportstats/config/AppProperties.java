package ua.supportstats.config;

import java.time.ZoneId;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Налаштування застосунку. Значення беруться зі змінних середовища (.env). */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @DefaultValue("Europe/Kyiv") ZoneId timeZone,
        @DefaultValue Sync sync,
        @DefaultValue Jira jira,
        @DefaultValue Binotel binotel,
        @DefaultValue Telegram telegram,
        @DefaultValue Outlook outlook,
        @DefaultValue Viber viber,
        @DefaultValue WhatsApp whatsapp,
        @DefaultValue Admin admin,
        @DefaultValue("false") boolean demoData) {

    public record Sync(
            @DefaultValue("10") int intervalMinutes,
            @DefaultValue("15") int overlapMinutes,
            @DefaultValue("30") int initialDays,
            @DefaultValue("12") int chatGapHours) {
    }

    public record Jira(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("cloud") String deployment,
            @DefaultValue("") String baseUrl,
            @DefaultValue("") String email,
            @DefaultValue("") String apiToken,
            @DefaultValue List<String> projects,
            @DefaultValue("") String extraJql) {

        public boolean isCloud() {
            return !"datacenter".equalsIgnoreCase(deployment);
        }

        public String normalizedBaseUrl() {
            return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        }
    }

    public record Binotel(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String key,
            @DefaultValue("") String secret,
            @DefaultValue("https://api.binotel.com/api/4.0") String apiUrl) {
    }

    /** Telegram-бот: додається в чати підтримки, повідомлення забираються через getUpdates. */
    public record Telegram(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String botToken,
            @DefaultValue List<String> staffUsernames,
            @DefaultValue("https://api.telegram.org") String apiUrl) {

        public boolean isStaff(String username) {
            if (username == null || username.isBlank()) return false;
            String u = username.replace("@", "").strip();
            return staffUsernames.stream().anyMatch(s -> s.replace("@", "").strip().equalsIgnoreCase(u));
        }
    }

    /** Outlook / Microsoft 365 через Microsoft Graph (додаток з правом Mail.Read). */
    public record Outlook(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String tenantId,
            @DefaultValue("") String clientId,
            @DefaultValue("") String clientSecret,
            @DefaultValue List<String> mailboxes,
            @DefaultValue List<String> staffDomains,
            @DefaultValue("https://graph.microsoft.com/v1.0") String graphUrl,
            @DefaultValue("https://login.microsoftonline.com") String loginUrl) {

        public boolean isStaff(String email) {
            if (email == null || email.isBlank()) return false;
            String e = email.strip().toLowerCase();
            if (mailboxes.stream().anyMatch(m -> m.strip().equalsIgnoreCase(e))) return true;
            return staffDomains.stream().map(d -> d.strip().toLowerCase().replace("@", ""))
                    .filter(d -> !d.isEmpty()).anyMatch(d -> e.endsWith("@" + d));
        }
    }

    /** Viber-бот: повідомлення приходять на вебхук /webhooks/viber. */
    public record Viber(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String authToken,
            @DefaultValue("Viber-бот") String botName,
            @DefaultValue("https://chatapi.viber.com/pa") String apiUrl) {
    }

    /** WhatsApp Business Cloud API: повідомлення приходять на вебхук /webhooks/whatsapp. */
    public record WhatsApp(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("") String verifyToken,
            @DefaultValue("") String appSecret) {
    }

    /** Перший адміністратор: створюється при старті, якщо користувачів ще немає. */
    public record Admin(
            @DefaultValue("admin") String username,
            @DefaultValue("") String password) {
    }
}
