package ua.supportstats.web;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ua.supportstats.config.AppProperties;
import ua.supportstats.service.AuditService;
import ua.supportstats.service.AuditService.Action;
import ua.supportstats.service.AuditService.Entry;
import ua.supportstats.service.AuditService.Module;
import ua.supportstats.service.ExcelSheets;

/** «Історія змін»: хто, коли і що змінив. Менеджери бачать спільні модулі, керівник відділу — усі. */
@Controller
public class HistoryController {
    private static final int SIZE = 50;

    private final AuditService audit;
    private final ZoneId zone;

    public HistoryController(AuditService audit, AppProperties props) {
        this.audit = audit;
        this.zone = props.timeZone();
    }

    @GetMapping("/history")
    public String index(@RequestParam(defaultValue = "") String module, @RequestParam(defaultValue = "") String user,
                        @RequestParam(defaultValue = "") String action, @RequestParam(defaultValue = "") String from,
                        @RequestParam(defaultValue = "") String to, @RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = "") String entity, @RequestParam(defaultValue = "0") int page,
                        Authentication auth, Model model) {
        boolean admin = isAdmin(auth);
        AuditService.Query query = query(module, user, action, from, to, q, entity, admin, model);
        AuditService.Page p = audit.search(query, admin, Math.max(0, page), SIZE);
        model.addAttribute("p", p);
        model.addAttribute("days", byDay(p.rows()));
        model.addAttribute("modules", AuditService.visibleModules(admin));
        model.addAttribute("actions", java.util.Arrays.stream(Action.values())
                .filter(a -> admin || (a != Action.LOGIN && a != Action.LOGIN_FAILED)).toList());
        model.addAttribute("people", audit.people());
        model.addAttribute("module", query.module() == null ? "" : query.module().name());
        model.addAttribute("user", user);
        model.addAttribute("action", query.action() == null ? "" : query.action().name());
        model.addAttribute("from", query.from() == null ? "" : query.from().toString());
        model.addAttribute("to", query.to() == null ? "" : query.to().toString());
        model.addAttribute("q", q);
        model.addAttribute("entity", query.entityId() == null ? "" : String.valueOf(query.entityId()));
        model.addAttribute("today", LocalDate.now(zone).toString());
        model.addAttribute("weekAgo", LocalDate.now(zone).minusDays(6).toString());
        model.addAttribute("monthAgo", LocalDate.now(zone).minusDays(29).toString());
        model.addAttribute("filterQuery", filterQuery(model));
        return "history/index";
    }

    /** Excel-вивантаження історії (лише керівник відділу — закрито в SecurityConfig). */
    @GetMapping("/history/export.xlsx")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "") String module, @RequestParam(defaultValue = "") String user,
                                         @RequestParam(defaultValue = "") String action, @RequestParam(defaultValue = "") String from,
                                         @RequestParam(defaultValue = "") String to, @RequestParam(defaultValue = "") String q,
                                         @RequestParam(defaultValue = "") String entity, Authentication auth) throws Exception {
        boolean admin = isAdmin(auth);
        AuditService.Query query = query(module, user, action, from, to, q, entity, admin, null);
        List<Object[]> rows = new ArrayList<>();
        for (Entry e : audit.search(query, admin, 0, 20000).rows()) {
            rows.add(new Object[]{e.at().atZone(zone).toLocalDateTime(), e.userName(), e.module().getLabel(), e.action().getLabel(),
                    e.entityLabel(), e.message(), String.join("\n", e.details()), e.ip()});
        }
        byte[] body = ExcelSheets.write(new ExcelSheets.SheetData("Історія змін", List.of(new ExcelSheets.Col("Дата і час", 17),
                new ExcelSheets.Col("Хто", 24), new ExcelSheets.Col("Модуль", 24), new ExcelSheets.Col("Дія", 14),
                new ExcelSheets.Col("Запис", 34), new ExcelSheets.Col("Що зроблено", 50), new ExcelSheets.Col("Зміни", 60),
                new ExcelSheets.Col("IP", 16)), rows));
        return ExcelHttp.file("istoriia_zmin", body, zone);
    }

    private AuditService.Query query(String module, String user, String action, String from, String to, String q, String entity,
                                     boolean admin, Model model) {
        Module m = parse(Module.class, module);
        if (m != null && m.isAdminOnly() && !admin) {
            if (model != null) model.addAttribute("error", "Історію цього модуля бачить лише керівник відділу.");
            m = null;
        }
        Action a = parse(Action.class, action);
        return new AuditService.Query(m, num(user), a, date(from), date(to), q, m == null ? null : num(entity));
    }

    /** Групування за днями: «Сьогодні», «Вчора», «22.12.2026». */
    private Map<LocalDate, List<Entry>> byDay(List<Entry> rows) {
        Map<LocalDate, List<Entry>> m = new LinkedHashMap<>();
        for (Entry e : rows) m.computeIfAbsent(e.at().atZone(zone).toLocalDate(), k -> new ArrayList<>()).add(e);
        return m;
    }

    private static String filterQuery(Model model) {
        StringBuilder sb = new StringBuilder();
        for (String k : List.of("module", "user", "action", "from", "to", "q", "entity")) {
            Object v = model.getAttribute(k);
            if (v != null && !v.toString().isBlank())
                sb.append(sb.isEmpty() ? "" : "&").append(k).append('=').append(java.net.URLEncoder.encode(v.toString(), java.nio.charset.StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private static boolean isAdmin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String v) {
        try {
            return v == null || v.isBlank() ? null : Enum.valueOf(type, v);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Long num(String v) {
        try {
            return v == null || v.isBlank() ? null : Long.parseLong(v.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate date(String v) {
        try {
            return v == null || v.isBlank() ? null : LocalDate.parse(v);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
