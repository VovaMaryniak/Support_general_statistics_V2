package ua.supportstats.config;

import org.springframework.security.web.util.matcher.RegexRequestMatcher;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    org.springframework.security.core.session.SessionRegistry sessionRegistry() {
        return new org.springframework.security.core.session.SessionRegistryImpl();
    }

    @Bean
    static org.springframework.security.web.session.HttpSessionEventPublisher httpSessionEventPublisher() {
        return new org.springframework.security.web.session.HttpSessionEventPublisher();
    }

    /** Запит із JavaScript (fetch / XHR), який очікує JSON, а не сторінку. */
    static boolean isScriptRequest(jakarta.servlet.http.HttpServletRequest req) {
        String accept = req.getHeader("Accept");
        return "XMLHttpRequest".equals(req.getHeader("X-Requested-With"))
                || (accept != null && accept.contains("application/json") && !accept.contains("text/html"));
    }

    private static org.springframework.security.web.AuthenticationEntryPoint entryPoint() {
        var login = new org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint("/login");
        return (req, res, e) -> {
            if (isScriptRequest(req)) res.sendError(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED);
            else login.commence(req, res, e);
        };
    }

    /** Сайт працює лише через HTTPS (Render або SESSION_COOKIE_SECURE=true) — cookie лише по HTTPS. */
    static boolean httpsOnly() {
        String v = System.getenv("SESSION_COOKIE_SECURE");
        if (v == null || v.isBlank()) v = System.getenv("RENDER");
        return "true".equalsIgnoreCase(v == null ? "" : v.strip());
    }

    /** Політика вмісту: скрипти, стилі, зображення й запити — лише з нашого сайту; заборона вбудовування в чужі сторінки. */
    static final String CSP = "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self'; object-src 'none'; "
            + "base-uri 'self'; frame-ancestors 'none'";

    @Bean
    @org.springframework.context.annotation.DependsOn("flywayInitializer")
    SecurityFilterChain filterChain(HttpSecurity http, ua.supportstats.service.ActingHeadService acting,
                                    ua.supportstats.service.LoginGuard guard,
                                    org.springframework.jdbc.core.JdbcTemplate jdbc) throws Exception {
        http
                // Захист від підбору пароля: тимчасове блокування після кількох невдалих спроб
                .addFilterBefore(new LoginGuardFilter(guard), org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
                // В.о. керівника відділу: права керівника на визначений період
                .addFilterBefore(new ActingHeadFilter(acting), org.springframework.security.web.access.intercept.AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/css/**", "/js/**", "/favicon.svg", "/favicon.ico", "/login", "/error",
                                "/actuator/health", "/actuator/health/**", "/webhooks/**").permitAll()
                        .requestMatchers("/users/**", "/sync/**", "/demo/**", "/categories/**", "/absences/**", "/directions/**",
                                "/import", "/import/**", "/history", "/history/**", "/errors/**").hasRole("ADMIN")
                        // Анонси оновлень: читають усі, публікує й редагує лише керівник відділу
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/updates", "/updates/**").hasRole("ADMIN")
                        // Експорт та імпорт Excel на всіх сторінках — лише керівник відділу технічної підтримки
                        .requestMatchers(RegexRequestMatcher.regexMatcher("^/([^?]*/)?export\\.xlsx(\\?.*)?$"),
                                RegexRequestMatcher.regexMatcher("^/([^?]*/)?import(\\?.*)?$")).hasRole("ADMIN")
                        // Відпрацювання: переглядають усі, вносять і видаляють лише керівники відділу
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/workoffs/**").hasRole("ADMIN")
                        // Інструкції МІС: додають і редагують усі, видаляє лише керівник відділу
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/instructions/*/delete").hasRole("ADMIN")
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/bugs/*/delete").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .formLogin(form -> form.loginPage("/login").defaultSuccessUrl("/", false).permitAll())
                .logout(logout -> logout.logoutUrl("/logout").logoutSuccessUrl("/login?logout"))
                // Реєстр сесій: щоб завершити вхід користувача, якому змінили логін/пароль або вимкнули доступ
                .sessionManagement(s -> s.maximumSessions(-1).sessionRegistry(sessionRegistry()).expiredUrl("/login?expired"))
                // Ключ підпису — секрет із середовища або бази, а не з коду (код репозиторію публічний)
                .rememberMe(rm -> { rm.key(RememberMeKey.resolve(jdbc)).tokenValiditySeconds(14 * 24 * 3600); if (httpsOnly()) rm.useSecureCookie(true); })
                // Вебхуки викликають зовнішні сервіси: замість CSRF — перевірка підпису
                .csrf(csrf -> csrf.ignoringRequestMatchers("/webhooks/**"))
                .exceptionHandling(ex -> ex
                        // Сесія застаріла і форма прийшла зі старим CSRF-токеном — окрема сторінка 419
                        .accessDeniedHandler((req, res, e) -> {
                            if (e instanceof org.springframework.security.web.csrf.CsrfException) res.sendError(419);
                            else res.sendError(jakarta.servlet.http.HttpServletResponse.SC_FORBIDDEN);
                        })
                        // Запити з JavaScript без входу — 401 у JSON замість переходу на сторінку входу
                        .authenticationEntryPoint(entryPoint()))
                .headers(h -> h
                        .frameOptions(f -> f.deny())
                        .contentSecurityPolicy(c -> c.policyDirectives(CSP))
                        .referrerPolicy(r -> r.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=(), payment=(), usb=()"))
                        .crossOriginOpenerPolicy(o -> o.policy(org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy.SAME_ORIGIN))
                        .httpStrictTransportSecurity(s -> s.includeSubDomains(true).maxAgeInSeconds(31536000)));
        return http.build();
    }
}
