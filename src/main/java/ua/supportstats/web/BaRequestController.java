package ua.supportstats.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.BaRequest;
import ua.supportstats.service.BaRequestExportService;
import ua.supportstats.service.BaRequestService;
import ua.supportstats.service.UserService;

/** Запити від закладів на обговорення з бізнес-аналітиками. */
@Controller
@RequestMapping("/requests")
public class BaRequestController {
    private static final int PAGE_SIZE = 20;

    private final BaRequestService service;
    private final UserService users;
    private final BaRequestExportService exporter;
    private final ZoneId zone;

    public BaRequestController(BaRequestService service, UserService users, BaRequestExportService exporter,
                               AppProperties props) {
        this.service = service;
        this.users = users;
        this.exporter = exporter;
        this.zone = props.timeZone();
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
        var query = query(me, admin, st, manager, q);

        var result = service.page(query, PageRequest.of(Math.max(page, 0), PAGE_SIZE,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        var counts = service.counts(query);
        long total = counts.values().stream().mapToLong(Long::longValue).sum();

        Map<String, String> base = new LinkedHashMap<>();
        if (!manager.isBlank()) base.put("manager", manager);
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
        model.addAttribute("managers", service.managers());
        model.addAttribute("today", LocalDate.now(zone).toString());
        return "requests/index";
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "") String status,
                                         @RequestParam(defaultValue = "") String manager,
                                         @RequestParam(defaultValue = "") String q,
                                         Authentication principal) throws Exception {
        var query = query(me(principal), isAdmin(principal), parseStatus(status), manager, q);
        byte[] body = exporter.export(service.all(query));
        String name = "zapyty_ba_" + LocalDate.now(zone) + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }

    /**
     * Запити всіх менеджерів відділу бачать усі (можна вибрати менеджера або «Лише мої»).
     * Змінювати запит може лише менеджер, який його зафіксував, або керівник відділу.
     */
    private static BaRequestService.Query query(AppUser me, boolean admin, BaRequest.Status st, String manager, String q) {
        Long managerId = manager.isBlank() ? null : (manager.equals("me") ? me.getId() : parseLong(manager));
        return new BaRequestService.Query(managerId, st, q);
    }

    @PostMapping
    public String create(@RequestParam(defaultValue = "") String establishment,
                         @RequestParam(defaultValue = "") String contactPerson,
                         @RequestParam(defaultValue = "") String text,
                         @RequestParam(defaultValue = "") String requestDate,
                         @RequestParam(defaultValue = "") String phone,
                         @RequestParam(defaultValue = "") String receiverId,
                         Authentication principal, RedirectAttributes flash) {
        try {
            service.create(me(principal), establishment, contactPerson, text, details(requestDate, phone, receiverId));
            flash.addFlashAttribute("success", "Запит додано — статус «" + BaRequest.Status.NEW.getLabel() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("establishment", establishment);
            draft.put("contactPerson", contactPerson);
            draft.put("text", text);
            draft.put("requestDate", requestDate);
            draft.put("phone", phone);
            draft.put("receiverId", receiverId);
            flash.addFlashAttribute("draft", draft);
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
                         @RequestParam(defaultValue = "") String requestDate,
                         @RequestParam(defaultValue = "") String phone,
                         @RequestParam(defaultValue = "") String receiverId,
                         @RequestParam(defaultValue = "") String back,
                         Authentication principal, RedirectAttributes flash) {
        try {
            var before = service.find(id).map(BaRequestController::snapshot).orElse(java.util.Map.of());
            service.update(id, me(principal), isAdmin(principal), establishment, contactPerson, text,
                    parseStatusOr(status, BaRequest.Status.NEW), decisionComment, details(requestDate, phone, receiverId));
            service.find(id).ifPresent(r -> {
                ua.supportstats.service.Audit.target(r.getId(), r.getEstablishment(), "");
                ua.supportstats.service.Audit.changes(before, snapshot(r));
            });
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
            var before = service.find(id).map(BaRequestController::snapshot).orElse(java.util.Map.of());
            service.setStatus(id, me(principal), isAdmin(principal), s);
            service.find(id).ifPresent(r -> {
                ua.supportstats.service.Audit.target(r.getId(), r.getEstablishment(), "");
                ua.supportstats.service.Audit.changes(before, snapshot(r));
            });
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

    private static BaRequestService.Details details(String date, String phone, String receiverId) {
        LocalDate d;
        try {
            d = date.isBlank() ? null : LocalDate.parse(date.strip());
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("Невірна дата звернення");
        }
        return new BaRequestService.Details(d, phone, receiverId.isBlank() ? null : parseLong(receiverId));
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

    private static java.util.Map<String, String> snapshot(BaRequest r) {
        return ua.supportstats.service.Audit.snapshot("Заклад", r.getEstablishment(), "Контактна особа", r.getContactPerson(), "Телефон ініціатора", r.getInitiatorPhone(),
                "Дата звернення", r.getRequestDate(), "Менеджер, що отримав запит", r.getReceiverName(), "Текст запиту", r.getText(),
                "Статус", r.getStatus().getLabel(), "Коментар рішення", r.getDecisionComment());
    }
}
