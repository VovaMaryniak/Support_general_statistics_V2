package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import ua.supportstats.domain.AppUser;
import ua.supportstats.service.LoginGuard;
import ua.supportstats.service.UserService;
import ua.supportstats.web.SafeRedirect;

/** Техніка безпеки: підбір пароля, заголовки, перенаправлення, вимоги до паролів. */
@AutoConfigureMockMvc
class SecurityHardeningTest extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired LoginGuard guard;

    @Test
    void bruteForceIsLocked() throws Exception {
        users.create("brute_m1", "Менеджер Підбір", "password123", AppUser.Role.USER);
        for (int i = 0; i < 5; i++) {
            mvc.perform(formLogin("/login").user("brute_m1").password("wrong-" + i)).andExpect(redirectedUrl("/login?error"));
        }
        // навіть правильний пароль не приймається, поки діє блокування
        mvc.perform(formLogin("/login").user("brute_m1").password("password123"))
                .andExpect(redirectedUrl("/login?locked=15"));
        mvc.perform(get("/login").param("locked", "15")).andExpect(content().string(containsString("Забагато невдалих спроб")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'LOGIN_FAILED' AND message LIKE '%заблоковано%'",
                Integer.class)).isEqualTo(1);
        // інший логін не заблоковано
        users.create("brute_m2", "Менеджер Другий", "password123", AppUser.Role.USER);
        mvc.perform(formLogin("/login").user("brute_m2").password("password123")).andExpect(redirectedUrl("/"));
        // керівник знімає блокування
        guard.unlock("brute_m1");
        mvc.perform(formLogin("/login").user("brute_m1").password("password123")).andExpect(redirectedUrl("/"));
    }

    @Test
    void securityHeaders() throws Exception {
        mvc.perform(get("/").with(user("u").roles("USER"))).andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Permissions-Policy", containsString("camera=()")))
                .andExpect(header().string("Cache-Control", containsString("no-store")));
        // HSTS — лише для HTTPS
        mvc.perform(get("/").secure(true).with(user("u").roles("USER")))
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=31536000")));
        assertThat(SafeRedirect.isLocal("/requests?x=1")).isTrue();
    }

    @Test
    void openRedirectIsBlocked() {
        assertThat(SafeRedirect.isLocal("//evil.com")).isFalse();
        assertThat(SafeRedirect.isLocal("/\\evil.com")).isFalse();
        assertThat(SafeRedirect.isLocal("/a\\b")).isFalse();
        assertThat(SafeRedirect.isLocal("https://evil.com")).isFalse();
        assertThat(SafeRedirect.isLocal("/x\r\nSet-Cookie: a=b")).isFalse();
        assertThat(SafeRedirect.within("/requestsevil", "/requests", "/requests")).isEqualTo("/requests");
        assertThat(SafeRedirect.within("/requests?status=NEW", "/requests", "/r")).isEqualTo("/requests?status=NEW");
    }

    @Test
    void passwordPolicy() {
        assertThatThrownBy(() -> users.create("pw_a", "А", "abcdefgh", AppUser.Role.USER)).hasMessageContaining("літери, і цифри");
        assertThatThrownBy(() -> users.create("pw_b", "Б", "12345678", AppUser.Role.USER)).hasMessageContaining("літери, і цифри");
        assertThatThrownBy(() -> users.create("pw_c", "В", "a1a1a1a1", AppUser.Role.USER)).hasMessageContaining("простий");
        assertThat(users.create("pw_d", "Г", "Kyiv2026", AppUser.Role.USER)).isNotNull();
    }
}
