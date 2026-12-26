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

    private final ua.supportstats.repo.BugRepository bugs;
    private ua.supportstats.service.NoteService notes;

    @org.springframework.beans.factory.annotation.Autowired
    void setNotes(ua.supportstats.service.NoteService notes) {
        this.notes = notes;
    }

    /** Прострочені нагадування поточного користувача — лічильник у меню «Закладки та нагадування». */
    @ModelAttribute("notesDue")
    public long notesDue() {
        AppUser u = currentUser();
        return u == null || notes == null ? 0 : notes.dueCount(u);
    }

    public GlobalModel(UserService users, ua.supportstats.service.DirectionService directions,
                       ua.supportstats.repo.BugRepository bugs) {
        this.users = users;
        this.directions = directions;
        this.bugs = bugs;
    }

    private ua.supportstats.service.SystemUpdateService updates;

    @org.springframework.beans.factory.annotation.Autowired
    void setUpdates(ua.supportstats.service.SystemUpdateService updates) {
        this.updates = updates;
    }

    /** Нові анонси оновлень, яких користувач ще не бачив — лічильник у меню «Анонси оновлень». */
    @ModelAttribute("updatesUnread")
    public long updatesUnread() {
        AppUser u = currentUser();
        if (u == null || updates == null || u.getId() == null) return 0;
        return updates.unread(u.getId(), isAdmin());
    }

    /** Скільки клієнтам треба повідомити про виправлені баги — лічильник у меню «Баги та фідбек». */
    @ModelAttribute("bugFeedbackPending")
    public long bugFeedbackPending() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !a.isAuthenticated() || "anonymousUser".equals(a.getName())) return 0;
        return bugs.countPendingFeedback();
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

    private ua.supportstats.service.ActingHeadService acting;

    @org.springframework.beans.factory.annotation.Autowired
    void setActing(ua.supportstats.service.ActingHeadService acting) {
        this.acting = acting;
    }

    /** Хто сьогодні виконує обов'язки керівника відділу (або null). */
    @ModelAttribute("actingHead")
    public ua.supportstats.domain.ActingHead actingHead() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (acting == null || a == null || !a.isAuthenticated() || "anonymousUser".equals(a.getName())) return null;
        return acting.current().orElse(null);
    }

    /** Поточний користувач — в.о. керівника відділу. */
    @ModelAttribute("isActingHead")
    public boolean isActingHead() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getAuthorities().stream().anyMatch(g -> ua.supportstats.config.ActingHeadFilter.ROLE_ACTING.equals(g.getAuthority()));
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
