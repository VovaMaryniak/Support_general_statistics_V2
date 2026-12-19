package ua.supportstats.web;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.integration.SyncScheduler;
import ua.supportstats.repo.SyncLogRepository;
import ua.supportstats.service.DemoDataService;
import ua.supportstats.service.UserService;

@Controller
public class AdminController {
    public record SourceCard(Source source, boolean enabled, SyncLog last, String hint) {
    }

    private final UserService users;
    private final SyncScheduler scheduler;
    private final SyncLogRepository logs;
    private final DemoDataService demo;
    private final AppProperties props;

    public AdminController(UserService users, SyncScheduler scheduler, SyncLogRepository logs,
                           DemoDataService demo, AppProperties props) {
        this.users = users;
        this.scheduler = scheduler;
        this.logs = logs;
        this.demo = demo;
        this.props = props;
    }

    // ---------- Синхронізація ----------

    @GetMapping("/sync")
    public String sync(Model model) {
        List<SourceCard> cards = new ArrayList<>();
        cards.add(new SourceCard(Source.JIRA, scheduler.isEnabled(Source.JIRA),
                logs.findFirstBySourceOrderByStartedAtDesc(Source.JIRA).orElse(null),
                "JIRA_ENABLED, JIRA_BASE_URL, JIRA_EMAIL, JIRA_API_TOKEN, JIRA_PROJECTS"));
        cards.add(new SourceCard(Source.BINOTEL, scheduler.isEnabled(Source.BINOTEL),
                logs.findFirstBySourceOrderByStartedAtDesc(Source.BINOTEL).orElse(null),
                "BINOTEL_ENABLED, BINOTEL_KEY, BINOTEL_SECRET"));
        model.addAttribute("cards", cards);
        model.addAttribute("logs", logs.findTop50ByOrderByStartedAtDesc());
        model.addAttribute("interval", props.sync().intervalMinutes());
        model.addAttribute("hasDemo", demo.hasDemo());
        return "sync/index";
    }

    @PostMapping("/sync/{source}")
    public String runSync(@PathVariable String source, RedirectAttributes flash) {
        Source s = Source.valueOf(source.toUpperCase());
        if (!scheduler.isEnabled(s)) {
            flash.addFlashAttribute("error", s.getLabel() + ": джерело не увімкнене в налаштуваннях (.env)");
            return "redirect:/sync";
        }
        SyncLog log = scheduler.runOne(s);
        if (log.getStatus() == SyncLog.Status.SUCCESS) {
            flash.addFlashAttribute("success", s.getLabel() + ": нових " + log.getCreatedCount() + ", оновлених " + log.getUpdatedCount());
        } else {
            flash.addFlashAttribute("error", s.getLabel() + ": помилка — " + log.getError());
        }
        return "redirect:/sync";
    }

    @PostMapping("/demo/generate")
    public String demoGenerate(RedirectAttributes flash) {
        flash.addFlashAttribute("success", "Створено тестових звернень: " + demo.generate(60));
        return "redirect:/sync";
    }

    @PostMapping("/demo/clear")
    public String demoClear(RedirectAttributes flash) {
        flash.addFlashAttribute("success", "Видалено тестових звернень: " + demo.clear());
        return "redirect:/sync";
    }

    // ---------- Користувачі ----------

    @GetMapping("/users")
    public String users(Model model) {
        model.addAttribute("users", users.all());
        model.addAttribute("roles", AppUser.Role.values());
        model.addAttribute("minPassword", UserService.MIN_PASSWORD);
        return "users/index";
    }

    @PostMapping("/users")
    public String createUser(@RequestParam String username, @RequestParam(defaultValue = "") String fullName,
                             @RequestParam String password, @RequestParam AppUser.Role role, RedirectAttributes flash) {
        try {
            users.create(username, fullName, password, role);
            flash.addFlashAttribute("success", "Користувача «" + username.strip() + "» додано");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users";
    }

    @PostMapping("/users/{id}")
    public String updateUser(@PathVariable long id, @RequestParam(defaultValue = "") String fullName,
                             @RequestParam AppUser.Role role, @RequestParam(defaultValue = "false") boolean enabled,
                             Principal principal, RedirectAttributes flash) {
        try {
            users.update(id, fullName, role, enabled, principal.getName());
            flash.addFlashAttribute("success", "Зміни збережено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users";
    }

    @PostMapping("/users/{id}/password")
    public String resetPassword(@PathVariable long id, @RequestParam String password, RedirectAttributes flash) {
        try {
            users.setPassword(id, password);
            flash.addFlashAttribute("success", "Пароль змінено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users";
    }
}
