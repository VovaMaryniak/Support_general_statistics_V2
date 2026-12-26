package ua.supportstats.web;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.domain.AppUser;
import ua.supportstats.service.SystemUpdateService;
import ua.supportstats.service.SystemUpdateService.Entry;
import ua.supportstats.service.SystemUpdateService.Kind;
import ua.supportstats.service.UserService;

/** «Анонси оновлень системи» — що змінилося в системі. Читають усі, публікує керівник відділу. */
@Controller
@RequestMapping("/updates")
public class SystemUpdateController {
    private static final String[] MONTHS = {"Січень", "Лютий", "Березень", "Квітень", "Травень", "Червень", "Липень",
            "Серпень", "Вересень", "Жовтень", "Листопад", "Грудень"};

    private final SystemUpdateService updates;
    private final UserService users;

    public SystemUpdateController(SystemUpdateService updates, UserService users) {
        this.updates = updates;
        this.users = users;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String kind, @RequestParam(required = false) Long edit,
                       Authentication auth, Model model) {
        boolean admin = auth.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
        AppUser me = users.byUsername(auth.getName());
        long seen = me == null ? Long.MAX_VALUE : updates.seenId(me.getId());
        List<Entry> all = updates.list(admin);
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Kind k : Kind.values()) counts.put(k.name(), all.stream().filter(e -> e.kind() == k).count());
        Kind filter = kind == null || kind.isBlank() ? null : Kind.parse(kind);
        List<Entry> shown = filter == null ? all : all.stream().filter(e -> e.kind() == filter).toList();
        // Групуємо за місяцями: «Грудень 2026» → записи
        Map<String, List<Entry>> byMonth = new LinkedHashMap<>();
        for (Entry e : shown) {
            String m = MONTHS[e.releasedOn().getMonthValue() - 1] + " " + e.releasedOn().getYear();
            byMonth.computeIfAbsent(m, x -> new java.util.ArrayList<>()).add(e);
        }
        model.addAttribute("byMonth", byMonth);
        model.addAttribute("total", all.size());
        model.addAttribute("counts", counts);
        model.addAttribute("kinds", Kind.values());
        model.addAttribute("kind", filter == null ? "" : filter.name());
        model.addAttribute("seenId", seen);
        model.addAttribute("newCount", all.stream().filter(e -> e.id() > seen).count());
        model.addAttribute("latest", all.isEmpty() ? null : all.get(0));
        model.addAttribute("today", LocalDate.now().toString());
        if (admin && edit != null) all.stream().filter(e -> e.id() == edit).findFirst().ifPresent(e -> model.addAttribute("editing", e));
        if (me != null) updates.markSeen(me.getId()); // відкрили сторінку — лічильник у меню обнуляється
        return "updates/index";
    }

    @PostMapping
    public String create(@RequestParam(required = false) LocalDate releasedOn, @RequestParam(defaultValue = "NEW") String kind,
                         @RequestParam(defaultValue = "false") boolean adminOnly, @RequestParam String title,
                         @RequestParam(defaultValue = "") String body, Authentication auth, RedirectAttributes flash) {
        if (title.isBlank()) {
            flash.addFlashAttribute("error", "Вкажіть заголовок оновлення.");
            return "redirect:/updates";
        }
        AppUser me = users.byUsername(auth.getName());
        long id = updates.create(releasedOn, Kind.parse(kind), adminOnly, title, body, me == null ? auth.getName() : me.getDisplayName());
        if (me != null) updates.markSeen(me.getId());
        flash.addFlashAttribute("success", "Оновлення опубліковано — менеджери побачать позначку в меню.");
        return "redirect:/updates#u" + id;
    }

    @PostMapping("/{id}")
    public String update(@PathVariable long id, @RequestParam(required = false) LocalDate releasedOn,
                         @RequestParam(defaultValue = "NEW") String kind, @RequestParam(defaultValue = "false") boolean adminOnly,
                         @RequestParam String title, @RequestParam(defaultValue = "") String body, RedirectAttributes flash) {
        if (title.isBlank()) {
            flash.addFlashAttribute("error", "Вкажіть заголовок оновлення.");
            return "redirect:/updates?edit=" + id;
        }
        updates.update(id, releasedOn, Kind.parse(kind), adminOnly, title, body);
        flash.addFlashAttribute("success", "Анонс оновлено.");
        return "redirect:/updates#u" + id;
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes flash) {
        updates.delete(id);
        flash.addFlashAttribute("success", "Анонс видалено.");
        return "redirect:/updates";
    }
}
