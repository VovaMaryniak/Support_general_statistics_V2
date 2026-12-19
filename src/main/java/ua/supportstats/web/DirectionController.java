package ua.supportstats.web;

import java.security.Principal;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.domain.Source;
import ua.supportstats.service.DirectionService;
import ua.supportstats.service.UserService;

/** Керування: відповідальні менеджери за напрямки звернень (Outlook, Jira Service Management). */
@Controller
@RequestMapping("/directions")
public class DirectionController {
    private final DirectionService service;
    private final UserService users;
    private final java.time.ZoneId zone;

    public DirectionController(DirectionService service, UserService users, ua.supportstats.config.AppProperties props) {
        this.service = service;
        this.users = users;
        this.zone = props.timeZone();
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("directions", service.all());
        model.addAttribute("modes", DirectionService.Mode.values());
        model.addAttribute("from30", java.time.LocalDate.now(zone).minusDays(29).toString());
        return "directions/index";
    }

    @PostMapping("/{source}/members")
    public String add(@PathVariable String source, @RequestParam(defaultValue = "") String userId,
                      Principal principal, RedirectAttributes flash) {
        try {
            Source s = source(source);
            if (userId.isBlank()) throw new IllegalArgumentException("Оберіть менеджера");
            var me = users.byUsername(principal.getName());
            var u = service.add(s, Long.parseLong(userId), me == null ? principal.getName() : me.getDisplayName());
            flash.addFlashAttribute("success", u.getDisplayName() + " — відповідальний за «" + s.getLabel() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/directions";
    }

    @PostMapping("/members/{id}/delete")
    public String remove(@PathVariable long id, RedirectAttributes flash) {
        try {
            var u = service.remove(id);
            flash.addFlashAttribute("success", u.getDisplayName() + " більше не відповідає за цей напрямок");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/directions";
    }

    @PostMapping("/members/{id}/move")
    public String move(@PathVariable long id, @RequestParam(defaultValue = "0") int delta, RedirectAttributes flash) {
        try {
            service.move(id, delta);
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/directions";
    }

    @PostMapping("/{source}/settings")
    public String settings(@PathVariable String source, @RequestParam(defaultValue = "false") boolean autoAssign,
                           @RequestParam(defaultValue = "ORDER") String mode, RedirectAttributes flash) {
        try {
            Source s = source(source);
            DirectionService.Mode m;
            try {
                m = DirectionService.Mode.valueOf(mode);
            } catch (IllegalArgumentException e) {
                m = DirectionService.Mode.ORDER;
            }
            service.settings(s, autoAssign, m);
            flash.addFlashAttribute("success", s.getLabel() + ": " + (autoAssign
                    ? "нові звернення автоматично отримують відповідального (" + m.getLabel().toLowerCase() + ")"
                    : "автопризначення вимкнено"));
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/directions";
    }

    private static Source source(String s) {
        try {
            Source src = Source.valueOf(s.toUpperCase());
            if (!DirectionService.isDirection(src)) throw new IllegalArgumentException("Невідомий напрямок");
            return src;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Невідомий напрямок");
        }
    }
}
