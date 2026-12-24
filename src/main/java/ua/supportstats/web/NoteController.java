package ua.supportstats.web;

import java.security.Principal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Note;
import ua.supportstats.service.NoteService;
import ua.supportstats.service.UserService;

/** «Закладки та нагадування»: особисті записи; кожен бачить і змінює лише свої. */
@Controller
@RequestMapping("/notes")
public class NoteController {
    private static final Set<String> TABS = Set.of("all", "reminders", "bookmarks", "done");
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private final NoteService service;
    private final UserService users;
    private final Fmt fmt;

    public NoteController(NoteService service, UserService users, Fmt fmt) {
        this.service = service;
        this.users = users;
        this.fmt = fmt;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "all") String tab, @RequestParam(defaultValue = "") String q,
                       @RequestParam(required = false) Long edit, Principal principal, Model model) {
        AppUser me = users.byUsername(principal.getName());
        String t = TABS.contains(tab) ? tab : "all";
        model.addAttribute("tab", t);
        model.addAttribute("q", q);
        model.addAttribute("rows", service.list(me, t, q));
        model.addAttribute("counts", service.counts(me));
        model.addAttribute("colors", Note.Color.values());
        model.addAttribute("repeats", Note.Repeat.values());
        LocalDateTime now = LocalDateTime.now(service.zone());
        model.addAttribute("nowLocal", now.format(LOCAL));
        model.addAttribute("inHour", now.plusHours(1).withSecond(0).withNano(0).format(LOCAL));
        model.addAttribute("tomorrow9", now.toLocalDate().plusDays(1).atTime(9, 0).format(LOCAL));
        model.addAttribute("zone", service.zone());
        if (edit != null && !model.containsAttribute("draft")) {
            try {
                Note n = service.get(edit, me);
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("title", n.getTitle());
                d.put("body", n.getBody());
                d.put("url", n.getUrl());
                d.put("color", n.getColor().name());
                d.put("pinned", n.isPinned());
                d.put("remind", n.getRemindAt() != null);
                d.put("remindAt", n.getRemindAt() == null ? "" : n.getRemindAt().atZone(service.zone()).toLocalDateTime().format(LOCAL));
                d.put("repeat", n.getRepeat().name());
                model.addAttribute("draft", d);
                model.addAttribute("editId", edit);
            } catch (IllegalArgumentException e) {
                model.addAttribute("error", e.getMessage());
            }
        } else if (edit != null) {
            model.addAttribute("editId", edit);
        }
        return "notes/index";
    }

    @PostMapping
    public String save(@RequestParam(required = false) Long id, @RequestParam(defaultValue = "") String title,
                       @RequestParam(defaultValue = "") String body, @RequestParam(defaultValue = "") String url,
                       @RequestParam(defaultValue = "DEFAULT") String color, @RequestParam(defaultValue = "false") boolean pinned,
                       @RequestParam(defaultValue = "false") boolean remind, @RequestParam(defaultValue = "") String remindAt,
                       @RequestParam(defaultValue = "NONE") String repeat, @RequestParam(defaultValue = "all") String tab,
                       Principal principal, RedirectAttributes flash) {
        AppUser me = users.byUsername(principal.getName());
        try {
            LocalDateTime at = null;
            if (remind) {
                if (remindAt.isBlank()) throw new IllegalArgumentException("Вкажіть дату й час нагадування");
                try {
                    at = LocalDateTime.parse(remindAt.length() > 16 ? remindAt.substring(0, 16) : remindAt, LOCAL);
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException("Невірні дата й час нагадування");
                }
            }
            Note n = service.save(id, new NoteService.Form(title, body, url, parse(Note.Color.class, color, Note.Color.DEFAULT),
                    pinned, at, parse(Note.Repeat.class, repeat, Note.Repeat.NONE)), me);
            flash.addFlashAttribute("success", (id == null ? (n.isReminder() ? "Нагадування створено" : "Закладку збережено")
                    : "Зміни збережено") + (n.isReminder() ? " — сповіщення прийде " + fmt.smart(n.getRemindAt()) : ""));
            return "redirect:/notes?tab=" + safeTab(tab);
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", title);
            d.put("body", body);
            d.put("url", url);
            d.put("color", color);
            d.put("pinned", pinned);
            d.put("remind", remind);
            d.put("remindAt", remindAt);
            d.put("repeat", repeat);
            flash.addFlashAttribute("draft", d);
            return "redirect:/notes?tab=" + safeTab(tab) + (id == null ? "" : "&edit=" + id) + "#new";
        }
    }

    @PostMapping("/{id}/done")
    public String done(@PathVariable long id, @RequestParam(defaultValue = "all") String tab, Principal p,
                       RedirectAttributes flash) {
        return act(tab, flash, () -> {
            Note r = service.complete(id, me(p));
            return r.isDone() ? "Позначено виконаним: «" + r.getTitle() + "»"
                    : "Виконано. Наступне нагадування — " + fmt.smart(r.getRemindAt());
        });
    }

    @PostMapping("/{id}/reopen")
    public String reopen(@PathVariable long id, @RequestParam(defaultValue = "all") String tab, Principal p,
                         RedirectAttributes flash) {
        return act(tab, flash, () -> "Запис повернуто: «" + service.reopen(id, me(p)).getTitle() + "»");
    }

    @PostMapping("/{id}/snooze")
    public String snooze(@PathVariable long id, @RequestParam(defaultValue = "15") String how,
                         @RequestParam(defaultValue = "all") String tab, Principal p,
                         RedirectAttributes flash) {
        return act(tab, flash, () -> "Нагадаю " + fmt.smart(service.snooze(id, how, me(p)).getRemindAt()));
    }

    @PostMapping("/{id}/pin")
    public String pin(@PathVariable long id, @RequestParam(defaultValue = "all") String tab, Principal p,
                      RedirectAttributes flash) {
        return act(tab, flash, () -> service.pin(id, me(p)).isPinned() ? "Закріплено вгорі" : "Відкріплено");
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, @RequestParam(defaultValue = "all") String tab, Principal p,
                         RedirectAttributes flash) {
        return act(tab, flash, () -> "Видалено: «" + service.delete(id, me(p)).getTitle() + "»");
    }

    /** Для сповіщень: нагадування, час яких настав (кожне повертається один раз), і скільки всього прострочених. */
    @GetMapping("/due")
    @ResponseBody
    public Map<String, Object> due(Principal p) {
        AppUser me = me(p);
        List<Map<String, Object>> items = service.takeToNotify(me).stream().map(n -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", n.getId());
            m.put("title", n.getTitle());
            m.put("body", n.getBody().length() > 300 ? n.getBody().substring(0, 300) + "…" : n.getBody());
            m.put("when", fmt.smart(n.getRemindAt()));
            m.put("repeat", n.getRepeat() == Note.Repeat.NONE ? "" : n.getRepeat().getLabel());
            return m;
        }).toList();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("due", service.dueCount(me));
        r.put("items", items);
        return r;
    }

    private String act(String tab, RedirectAttributes flash, Supplier<String> action) {
        try {
            flash.addFlashAttribute("success", action.get());
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/notes?tab=" + safeTab(tab);
    }

    /** Дії зі спливаючого сповіщення (без перезавантаження сторінки): done або snooze. */
    @PostMapping("/{id}/quick")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> quick(@PathVariable long id, @RequestParam String action,
                                                     @RequestParam(defaultValue = "15") String how, Principal p) {
        try {
            AppUser me = me(p);
            String msg = switch (action) {
                case "done" -> {
                    Note r = service.complete(id, me);
                    yield r.isDone() ? "Виконано" : "Виконано. Наступне — " + fmt.smart(r.getRemindAt());
                }
                case "snooze" -> "Нагадаю " + fmt.smart(service.snooze(id, how, me).getRemindAt());
                default -> throw new IllegalArgumentException("Невідома дія");
            };
            return ResponseEntity.ok(Map.of("ok", true, "message", msg, "due", service.dueCount(me)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "message", e.getMessage()));
        }
    }

    private AppUser me(Principal p) {
        return users.byUsername(p.getName());
    }

    private static String safeTab(String tab) {
        return TABS.contains(tab) ? tab : "all";
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String v, E def) {
        try {
            return Enum.valueOf(type, v);
        } catch (IllegalArgumentException | NullPointerException e) {
            return def;
        }
    }
}
