package ua.supportstats;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class SupportStatsApplication {
    public static void main(String[] args) {
        applyDatabaseUrl(System.getenv("DATABASE_URL"));
        SpringApplication.run(SupportStatsApplication.class, args);
    }

    /**
     * Хмарні сервіси (Render, Heroku тощо) дають адресу бази у форматі postgres://user:pass@host:port/db.
     * Перетворюємо її на JDBC-адресу та логін/пароль для Spring.
     */
    static void applyDatabaseUrl(String url) {
        if (url == null || !(url.startsWith("postgres://") || url.startsWith("postgresql://"))) return;
        URI uri = URI.create(url);
        String jdbc = "jdbc:postgresql://" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "") + uri.getPath()
                + (uri.getQuery() != null ? "?" + uri.getQuery() : "");
        System.setProperty("spring.datasource.url", jdbc);
        if (uri.getUserInfo() != null) {
            String[] parts = uri.getUserInfo().split(":", 2);
            System.setProperty("spring.datasource.username", URLDecoder.decode(parts[0], StandardCharsets.UTF_8));
            if (parts.length > 1) {
                System.setProperty("spring.datasource.password", URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
    }
}
