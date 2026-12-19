package ua.supportstats.config;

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
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/css/**", "/js/**", "/favicon.svg", "/favicon.ico", "/login", "/error",
                                "/actuator/health", "/actuator/health/**", "/webhooks/**").permitAll()
                        .requestMatchers("/users/**", "/sync/**", "/demo/**", "/categories/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .formLogin(form -> form.loginPage("/login").defaultSuccessUrl("/", false).permitAll())
                .logout(logout -> logout.logoutUrl("/logout").logoutSuccessUrl("/login?logout"))
                .rememberMe(rm -> rm.key("support-stats-remember").tokenValiditySeconds(14 * 24 * 3600))
                // Вебхуки викликають зовнішні сервіси: замість CSRF — перевірка підпису
                .csrf(csrf -> csrf.ignoringRequestMatchers("/webhooks/**"))
                .headers(h -> h.frameOptions(f -> f.deny()));
        return http.build();
    }
}
