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

    /** Перший адміністратор: створюється при старті, якщо користувачів ще немає. */
    public record Admin(
            @DefaultValue("admin") String username,
            @DefaultValue("") String password) {
    }
}
