package ua.supportstats.web;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.ReplyTemplate;
import ua.supportstats.service.Audit;
import ua.supportstats.service.ReplyTemplateService;
import ua.supportstats.service.ReplyTemplateService.Sort;
import ua.supportstats.service.UserService;

/** «Шаблони відповідей» на чати: спільна бібліотека готових текстів, які менеджер копіює й надсилає клієнту. */
@Controller
@RequestMapping("/templates")
public class ReplyTemplateController {
    private final ReplyTemplateService service;
    private final UserService users;
    private final ZoneId zone;

    public ReplyTemplateController(ReplyTemplateService service, UserService users, AppProperties props) {
        this.service = service;
        this.users = users;
        this.zone = props.timeZone();
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String group,
                       @RequestParam(defaultValue = "GROUP") String sort, @RequestParam(required = false) Long edit,
                       Authentication auth, Model model) {
        Sort s = sort(sort);
        model.addAttribute("rows", service.list(q, group, s));
        model.addAttribute("groups", service.groups());
        model.addAttribute("total", service.count());
        model.addAttribute("q", q);
        model.addAttribute("group", group);
        model.addAttribute("sort", s.name());
        model.addAttribute("me", users.byUsername(auth.getName()));
        if (edit != null) {
            model.addAttribute("editId", edit);
            if (!model.containsAttribute("draft")) {
                try {
                    ReplyTemplate t = service.get(edit);
                    model.addAttribute("draft", draft(t.getTitle(), t.getGroupName(), t.getBody()));
                } catch (IllegalArgumentException e) {
                    model.addAttribute("error", e.getMessage());
                    model.addAttribute("editId", null);
                }
            }
        }
        return "templates/index";
    }

    @PostMapping
    public String save(@RequestParam(required = false) Long id, @RequestParam(defaultValue = "") String title,
                       @RequestParam(defaultValue = "") String group, @RequestParam(defaultValue = "") String body,
                       @RequestParam(defaultValue = "") String back, Authentication auth, RedirectAttributes flash) {
        var me = users.byUsername(auth.getName());
        var f = new ReplyTemplateService.Form(title, group, body);
        try {
            Map<String, String> before = id == null ? Map.of() : snapshot(service.get(id));
            ReplyTemplate t = id == null ? service.create(f, me) : service.update(id, f, me);
            Audit.target(t.getId(), t.getTitle(), "/templates#t-" + t.getId());
            if (id != null) Audit.changes(before, snapshot(t));
            flash.addFlashAttribute("success", (id == null ? "Шаблон додано: «" : "Шаблон збережено: «") + t.getTitle() + "»");
            return "redirect:" + safeBack(back) + "#t-" + t.getId();
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            flash.addFlashAttribute("draft", draft(title, group, body));
            return "redirect:/templates" + (id == null ? "#new" : "?edit=" + id + "#new");
        }
    }

    @PostMapping("/{id}/pin")
    public String pin(@PathVariable long id, @RequestParam(defaultValue = "") String back, RedirectAttributes flash) {
        try {
            ReplyTemplate t = service.togglePin(id);
            Audit.target(t.getId(), t.getTitle(), "/templates#t-" + t.getId());
            flash.addFlashAttribute("success", t.isPinned() ? "«" + t.getTitle() + "» закріплено вгорі для всіх" : "«" + t.getTitle() + "» відкріплено");
            return "redirect:" + safeBack(back) + "#t-" + id;
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:" + safeBack(back);
        }
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, @RequestParam(defaultValue = "") String back, Authentication auth, RedirectAttributes flash) {
        try {
            ReplyTemplate t = service.delete(id, users.byUsername(auth.getName()), isAdmin(auth));
            Audit.target(id, t.getTitle(), "");
            flash.addFlashAttribute("success", "Шаблон видалено: «" + t.getTitle() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + safeBack(back);
    }

    /** Лічильник копіювань (викликається з браузера при натисканні «Копіювати»). */
    @PostMapping("/{id}/used")
    @ResponseBody
    public Map<String, Object> used(@PathVariable long id) {
        Audit.skip();
        service.used(id);
        return Map.of("ok", true);
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String group) throws Exception {
        return ExcelHttp.file("shablony_vidpovidei", service.export(q, group), zone);
    }

    @PostMapping("/import")
    public String importFile(@RequestParam(required = false) MultipartFile file, Authentication auth, RedirectAttributes flash) {
        var me = users.byUsername(auth.getName());
        ExcelHttp.importFile(file, flash, in -> service.importFile(in, me));
        return "redirect:/templates";
    }

    private static Map<String, String> snapshot(ReplyTemplate t) {
        return Audit.snapshot("Назва", t.getTitle(), "Група", t.getGroupName(), "Текст", t.getBody());
    }

    private static Map<String, String> draft(String title, String group, String body) {
        Map<String, String> d = new LinkedHashMap<>();
        d.put("title", title);
        d.put("group", group);
        d.put("body", body);
        return d;
    }

    private static Sort sort(String s) {
        try {
            return Sort.valueOf(s);
        } catch (IllegalArgumentException e) {
            return Sort.GROUP;
        }
    }

    /** Повертаємося лише на сторінку шаблонів (з її фільтрами). */
    static String safeBack(String back) {
        return back != null && back.matches("^/templates(\\?[^#\\r\\n]*)?$") ? back : "/templates";
    }

    private static boolean isAdmin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }
}
