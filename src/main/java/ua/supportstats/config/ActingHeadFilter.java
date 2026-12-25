package ua.supportstats.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import ua.supportstats.service.ActingHeadService;

/**
 * Виконувач обов'язків керівника відділу: у визначений період менеджер отримує права керівника (ROLE_ADMIN)
 * на кожному запиті. Сесія не змінюється — щойно період закінчиться, права зникнуть самі.
 */
public class ActingHeadFilter extends OncePerRequestFilter {
    public static final String ROLE_ACTING = "ROLE_ACTING_HEAD";

    private final ActingHeadService acting;

    public ActingHeadFilter(ActingHeadService acting) {
        this.acting = acting;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.isAuthenticated() && !(a instanceof AnonymousAuthenticationToken)
                && a.getAuthorities().stream().noneMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()))) {
            boolean isActing;
            try {
                isActing = acting.isActing(a.getName());
            } catch (RuntimeException e) {
                isActing = false;
            }
            if (isActing) {
                List<GrantedAuthority> roles = new ArrayList<>(a.getAuthorities());
                roles.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
                roles.add(new SimpleGrantedAuthority(ROLE_ACTING));
                UsernamePasswordAuthenticationToken t = UsernamePasswordAuthenticationToken.authenticated(a.getPrincipal(), a.getCredentials(), roles);
                t.setDetails(a.getDetails());
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(t);
                SecurityContextHolder.setContext(ctx);
            }
        }
        chain.doFilter(req, res);
    }
}
