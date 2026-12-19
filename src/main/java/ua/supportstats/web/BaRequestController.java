package ua.supportstats.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.BaRequest;
import ua.supportstats.service.BaRequestService;
import ua.supportstats.service.UserService;

/** Запити від закладів на обговорення з бізнес-аналітиками. */
@Controller
@RequestMapping("/requests")
public class BaRequestController {
    private static final int PAGE_SIZE = 20;

    private final BaRequestService service;
    private final UserService users;

    public BaRequestController(BaRequestService service, UserService users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String status,
                       @RequestParam(defaultValue = "") String manager,
                       @RequestParam(defaultValue = "") String q,
                       @RequestParam(defaultValue = "0") int page,
                       Authentication principal, Model model) {
        AppUser me = me(principal);
        boolean admin = isAdmin(principal);
        BaRequest.Status st = parseStatus(status);
        // Менеджер бачить лише свої запити; адміністратор — усі або вибраного менеджера.
        Long managerId = me.getId();
        if (admin) managerId = manager.isBlank() ? null : (manager.equals("me") ? me.getId() : parseLong(manager));
        var query = new BaRequestService.Query(managerId, st, q);

        var result = service.page(query, PageRequest.of(Math.max(page, 0), PAGE_SIZE,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        var counts = service.counts(query);
        long total = counts.values().stream().mapToLong(Long::longValue).sum();

        Map<String, String> base = new LinkedHashMap<>();
        if (admin && !manager.isBlank()) base.put("manager", manager);
        if (!q.isBlank()) base.put("q", q.strip());

        model.addAttribute("page", result);
        model.addAttribute("counts", counts);
        model.addAttribute("total", total);
        model.addAttribute("statuses", BaRequest.Status.values());
        model.addAttribute("status", st);
        model.addAttribute("manager", manager);
        model.addAttribute("q", q.strip());
        model.addAttribute("base", query(base));
        model.addAttribute("current", query(with(base, "status", st == null ? "" : st.name())));
        model.addAttribute("me", me);
        if (admin) model.addAttribute("managers", service.managers());
        return "requests/index";
    }

    @PostMapping
    public String create(@RequestParam(defaultValue = "") String establishment,
                         @RequestParam(defaultValue = "") String contactPerson,
                         @RequestParam(defaultValue = "") String text,
                         Authentication principal, RedirectAttributes flash) {
        try {
            service.create(me(principal), establishment, contactPerson, text);
            flash.addFlashAttribute("success", "Запит додано — він має статус «На розгляді»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            flash.addFlashAttribute("draft", Map.of("establishment", establishment, "contactPerson", contactPerson, "text", text));
        }
        return "redirect:/requests";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable long id,
                         @RequestParam(defaultValue = "") String establishment,
                         @RequestParam(defaultValue = "") String contactPerson,
                         @RequestParam(defaultValue = "") String text,
                         @RequestParam(defaultValue = "NEW") String status,
                         @RequestParam(defaultValue = "") String decisionComment,
                         @RequestParam(defaultValue = "") String back,
                         Authentication principal, RedirectAttributes flash) {
        try {
            service.update(id, me(principal), isAdmin(principal), establishment, contactPerson, text,
                    parseStatusOr(status, BaRequest.Status.NEW), decisionComment);
            flash.addFlashAttribute("success", "Запит збережено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + safeBack(back);
    }

    @PostMapping("/{id}/status")
    public String setStatus(@PathVariable long id, @RequestParam String status,
                            @RequestParam(defaultValue = "") String back,
                            Authentication principal, RedirectAttributes flash) {
        try {
            BaRequest.Status s = parseStatusOr(status, BaRequest.Status.NEW);
            service.setStatus(id, me(principal), isAdmin(principal), s);
            flash.addFlashAttribute("success", "Статус змінено: «" + s.getLabel() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + safeBack(back);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, @RequestParam(defaultValue = "") String back,
                         Authentication principal, RedirectAttributes flash) {
        try {
            service.delete(id, me(principal), isAdmin(principal));
            flash.addFlashAttribute("success", "Запит видалено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + safeBack(back);
    }

    private AppUser me(Authentication a) {
        AppUser u = users.byUsername(a.getName());
        if (u == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return u;
    }

    private static boolean isAdmin(Authentication a) {
        return a.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }

    private static String safeBack(String back) {
        return back.startsWith("/requests") && !back.startsWith("//") ? back : "/requests";
    }

    private static BaRequest.Status parseStatus(String s) {
        return parseStatusOr(s, null);
    }

    private static BaRequest.Status parseStatusOr(String s, BaRequest.Status def) {
        try {
            return s == null || s.isBlank() ? def : BaRequest.Status.valueOf(s.strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    private static Long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static Map<String, String> with(Map<String, String> m, String k, String v) {
        Map<String, String> c = new LinkedHashMap<>(m);
        if (v.isEmpty()) c.remove(k); else c.put(k, v);
        return c;
    }

    private static String query(Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> {
            if (!sb.isEmpty()) sb.append('&');
            sb.append(k).append('=').append(URLEncoder.encode(v, StandardCharsets.UTF_8));
        });
        return sb.toString();
    }
}
