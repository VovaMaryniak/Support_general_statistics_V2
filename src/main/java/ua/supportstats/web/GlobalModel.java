package ua.supportstats.web;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import ua.supportstats.domain.AppUser;
import ua.supportstats.service.UserService;

@ControllerAdvice
public class GlobalModel {
    private final UserService users;
    private final ua.supportstats.service.DirectionService directions;

    public GlobalModel(UserService users, ua.supportstats.service.DirectionService directions) {
        this.users = users;
        this.directions = directions;
    }

    /** Напрямки, за які відповідає поточний користувач (показуються в боковому меню). */
    @ModelAttribute("myDirections")
    public String myDirections() {
        var list = directions.directionsOf(currentUser());
        return list.stream().map(s -> s == ua.supportstats.domain.Source.JIRA ? "Jira SM" : s.getLabel())
                .collect(java.util.stream.Collectors.joining(", "));
    }

    /** Версія збірки (коміт) — щоб бачити, що на сервері вже нова версія. */
    @ModelAttribute("appVersion")
    public String appVersion() {
        return VERSION;
    }

    private static final String VERSION = buildVersion();

    private static String buildVersion() {
        String v = System.getenv("APP_VERSION");
        return v == null || v.isBlank() ? "dev" : v.strip();
    }

    @ModelAttribute("currentUser")
    public AppUser currentUser() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !a.isAuthenticated() || "anonymousUser".equals(a.getName())) return null;
        return users.byUsername(a.getName());
    }

    @ModelAttribute("isAdmin")
    public boolean isAdmin() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }

    @ModelAttribute("path")
    public String path(HttpServletRequest req) {
        return req.getRequestURI();
    }
}
