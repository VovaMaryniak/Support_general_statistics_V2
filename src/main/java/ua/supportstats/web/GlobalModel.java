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

    public GlobalModel(UserService users) {
        this.users = users;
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
