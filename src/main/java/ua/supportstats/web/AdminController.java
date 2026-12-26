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
import ua.supportstats.integration.ViberService;
import ua.supportstats.service.IntegrationState;
import ua.supportstats.service.UserSessions;
import ua.supportstats.repo.SyncLogRepository;
import ua.supportstats.service.DemoDataService;
import ua.supportstats.service.UserService;

@Controller
public class AdminController {
    /**
     * @param polled     програма сама забирає дані (інакше джерело надсилає їх на вебхук)
     * @param webhookUrl адреса вебхука для Viber / WhatsApp
     * @param lastEvent  коли вебхук востаннє отримав подію
     */
    public record SourceCard(Source source, boolean enabled, boolean polled, SyncLog last, String hint,
                             String about, String webhookUrl, java.time.Instant lastEvent) {
    }

    private final UserService users;
    private final SyncScheduler scheduler;
    private final SyncLogRepository logs;
    private final DemoDataService demo;
    private final AppProperties props;
    private final ViberService viber;
    private final IntegrationState state;
    private final UserSessions sessions;
    private final ua.supportstats.service.AbsenceService absences;
    private final ua.supportstats.service.ManagerNameService names;
    private ua.supportstats.service.ActingHeadService acting;

    @org.springframework.beans.factory.annotation.Autowired
    void setActing(ua.supportstats.service.ActingHeadService acting) {
        this.acting = acting;
    }

    /** Справжній керівник відділу (не в.о.). */
    private boolean isHead(Principal principal) {
        return users.byUsername(principal.getName()).getRole() == AppUser.Role.ADMIN;
    }

    /** В.о. керівника не змінює облікового запису самого керівника відділу. */
    private void guardHead(long targetId, Principal principal) {
        if (users.byId(targetId).getRole() == AppUser.Role.ADMIN && !isHead(principal))
            throw new IllegalArgumentException("Обліковий запис керівника відділу технічної підтримки може змінювати лише він сам");
    }

    public AdminController(UserService users, SyncScheduler scheduler, SyncLogRepository logs,
                           DemoDataService demo, AppProperties props, ViberService viber, IntegrationState state,
                           UserSessions sessions, ua.supportstats.service.AbsenceService absences,
                           ua.supportstats.service.ManagerNameService names) {
        this.names = names;
        this.sessions = sessions;
        this.absences = absences;
        this.viber = viber;
        this.state = state;
        this.users = users;
        this.scheduler = scheduler;
        this.logs = logs;
        this.demo = demo;
        this.props = props;
    }

    // ---------- Синхронізація ----------

    @GetMapping("/sync")
    public String sync(Model model) {
        String base = org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath()
                .build().toUriString();
        List<SourceCard> cards = new ArrayList<>();
        cards.add(polled(Source.JIRA, "JIRA_ENABLED, JIRA_BASE_URL, JIRA_EMAIL, JIRA_API_TOKEN, JIRA_PROJECTS",
                "Заявки з обраних проєктів Service Management."));
        cards.add(polled(Source.BINOTEL, "BINOTEL_ENABLED, BINOTEL_KEY, BINOTEL_SECRET",
                "Вхідні дзвінки: прийняті й пропущені, тривалість, менеджер."));
        cards.add(polled(Source.OUTLOOK, "OUTLOOK_ENABLED, OUTLOOK_TENANT_ID, OUTLOOK_CLIENT_ID, OUTLOOK_CLIENT_SECRET, OUTLOOK_MAILBOXES, OUTLOOK_STAFF_DOMAINS",
                "Листи у «Вхідних» скриньок підтримки (Microsoft 365). Один ланцюжок листів = одне звернення."));
        cards.add(polled(Source.TELEGRAM, "TELEGRAM_ENABLED, TELEGRAM_BOT_TOKEN, TELEGRAM_STAFF_USERNAMES",
                "Бот у чатах підтримки та особисті повідомлення боту. Одна розмова = одне звернення."));
        cards.add(webhook(Source.VIBER, "VIBER_ENABLED, VIBER_AUTH_TOKEN, VIBER_BOT_NAME",
                "Повідомлення клієнтів Viber-боту. Одна розмова = одне звернення.", base + "/webhooks/viber", "viber"));
        cards.add(webhook(Source.WHATSAPP, "WHATSAPP_ENABLED, WHATSAPP_VERIFY_TOKEN, WHATSAPP_APP_SECRET",
                "Повідомлення на номер WhatsApp Business (Cloud API). Одна розмова = одне звернення.", base + "/webhooks/whatsapp", "whatsapp"));
        model.addAttribute("cards", cards);
        model.addAttribute("gapHours", props.sync().chatGapHours());
        model.addAttribute("logs", logs.findTop50ByOrderByStartedAtDesc());
        model.addAttribute("interval", props.sync().intervalMinutes());
        model.addAttribute("hasDemo", demo.hasDemo());
        return "sync/index";
    }

    private SourceCard polled(Source s, String hint, String about) {
        return new SourceCard(s, scheduler.isEnabled(s), true,
                logs.findFirstBySourceOrderByStartedAtDesc(s).orElse(null), hint, about, null, null);
    }

    private SourceCard webhook(Source s, String hint, String about, String url, String key) {
        return new SourceCard(s, scheduler.isEnabled(s), false, null, hint, about, url,
                state.lastEvent(key).orElse(null));
    }

    @PostMapping("/sync/viber/webhook")
    public String registerViber(RedirectAttributes flash) {
        if (!viber.isEnabled()) {
            flash.addFlashAttribute("error", "Viber не увімкнений: задайте VIBER_ENABLED і VIBER_AUTH_TOKEN");
            return "redirect:/sync";
        }
        String url = org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/webhooks/viber").build().toUriString();
        try {
            String err = viber.registerWebhook(url);
            if (err == null) flash.addFlashAttribute("success", "Viber: вебхук зареєстровано — " + url);
            else flash.addFlashAttribute("error", "Viber відхилив реєстрацію: " + err);
        } catch (Exception e) {
            flash.addFlashAttribute("error", "Viber: " + e.getMessage());
        }
        return "redirect:/sync";
    }

    @PostMapping("/sync/{source}")
    public String runSync(@PathVariable String source, RedirectAttributes flash) {
        Source s;
        try {
            s = Source.valueOf(source.toUpperCase());
        } catch (IllegalArgumentException e) {
            return "redirect:/sync";
        }
        if (!SyncScheduler.isPolled(s)) {
            flash.addFlashAttribute("error", s.getLabel() + " надсилає повідомлення сам — ручний запуск не потрібен");
            return "redirect:/sync";
        }
        if (!scheduler.isEnabled(s)) {
            flash.addFlashAttribute("error", s.getLabel() + ": джерело не підключене — задайте змінні середовища");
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
        var all = users.all();
        model.addAttribute("users", all);
        var requestCounts = new java.util.HashMap<Long, Long>();
        all.forEach(u -> requestCounts.put(u.getId(), users.requestCount(u.getId())));
        model.addAttribute("requestCounts", requestCounts);
        model.addAttribute("absentNow", absences.currentByUser());
        model.addAttribute("unknownNames", names.unknown());
        model.addAttribute("roles", AppUser.Role.values());
        model.addAttribute("minPassword", UserService.MIN_PASSWORD);
        model.addAttribute("actingList", acting.list());
        model.addAttribute("actingCandidates", acting.candidates());
        model.addAttribute("actingToday", acting.today());
        return "users/index";
    }

    @PostMapping("/users")
    public String createUser(@RequestParam String username, @RequestParam(defaultValue = "") String fullName,
                             @RequestParam String password, @RequestParam AppUser.Role role, RedirectAttributes flash) {
        try {
            users.create(username, fullName, password, role);
            flash.addFlashAttribute("success", "Менеджера «" + username.strip() + "» додано");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users";
    }

    @PostMapping("/users/{id}")
    public String updateUser(@PathVariable long id, @RequestParam(defaultValue = "") String username,
                             @RequestParam(defaultValue = "") String fullName,
                             @RequestParam AppUser.Role role, @RequestParam(defaultValue = "false") boolean enabled,
                             Principal principal, RedirectAttributes flash,
                             jakarta.servlet.http.HttpServletRequest request, jakarta.servlet.http.HttpServletResponse response) {
        try {
            guardHead(id, principal);
            // знімок значень до зміни (у межах запиту це той самий об'єкт, що й після)
            AppUser current = users.byId(id);
            String oldUsername = current.getUsername(), oldName = current.getDisplayName();
            AppUser.Role oldRole = current.getRole();
            boolean renamedSelf = users.update(id, username, fullName, role, enabled, principal.getName());
            AppUser after = users.byId(id);
            if (!oldUsername.equals(after.getUsername()) || !after.isEnabled() || oldRole != after.getRole()) {
                sessions.expire(oldUsername); // старі сесії більше не відповідають обліковому запису
            }
            if (renamedSelf) { // власний логін змінено: поточна сесія належить старому імені — входимо заново
                new org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler()
                        .logout(request, response, org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication());
                return "redirect:/login?renamed";
            }
            flash.addFlashAttribute("success", oldName.equals(after.getDisplayName()) ? "Зміни збережено"
                    : "Зміни збережено. У зверненнях «" + oldName + "» тепер «" + after.getDisplayName() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users";
    }

    /** Прив'язати ім'я зі звернень до користувача. */
    @PostMapping("/users/names/bind")
    public String bindName(@RequestParam(defaultValue = "") String name, @RequestParam(defaultValue = "") String userId,
                           RedirectAttributes flash) {
        try {
            if (userId.isBlank()) throw new IllegalArgumentException("Оберіть користувача");
            int n = names.bind(name, Long.parseLong(userId));
            flash.addFlashAttribute("success", "«" + name + "» → «" + users.byId(Long.parseLong(userId)).getDisplayName()
                    + "»: оновлено звернень " + n);
        } catch (NumberFormatException e) {
            flash.addFlashAttribute("error", "Оберіть користувача");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users#names";
    }

    @PostMapping("/users/{id}/delete")
    public String deleteUser(@PathVariable long id, Principal principal, RedirectAttributes flash) {
        try {
            guardHead(id, principal);
            AppUser u = users.delete(id, principal.getName());
            sessions.expire(u.getUsername());
            flash.addFlashAttribute("success", "Користувача «" + u.getDisplayName() + "» видалено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users";
    }

    private ua.supportstats.service.LoginGuard loginGuard;

    @org.springframework.beans.factory.annotation.Autowired
    void setLoginGuard(ua.supportstats.service.LoginGuard g) {
        this.loginGuard = g;
    }

    @PostMapping("/users/{id}/password")
    public String resetPassword(@PathVariable long id, @RequestParam String password,
                                @RequestParam(defaultValue = "") String passwordConfirm, Principal principal,
                                RedirectAttributes flash) {
        try {
            if (!passwordConfirm.isEmpty() && !password.equals(passwordConfirm)) {
                throw new IllegalArgumentException("Паролі не збігаються");
            }
            guardHead(id, principal);
            users.setPassword(id, password);
            if (!users.byId(id).getUsername().equalsIgnoreCase(principal.getName())) sessions.expire(users.byId(id).getUsername());
            if (loginGuard != null) loginGuard.unlock(users.byId(id).getUsername()); // знімаємо блокування після підбору
            flash.addFlashAttribute("success", "Пароль змінено. Користувач увійде з новим паролем; запам'ятований вхід на його пристроях скинуто.");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users";
    }

    // ---------- Виконувач обов'язків керівника відділу ----------

    @PostMapping("/users/acting")
    public String addActing(@RequestParam(defaultValue = "") String userId, @RequestParam(defaultValue = "") String fromDate,
                            @RequestParam(defaultValue = "") String toDate, @RequestParam(defaultValue = "") String note,
                            Principal principal, RedirectAttributes flash) {
        try {
            if (!isHead(principal)) throw new IllegalArgumentException("Призначати виконувача обов'язків може лише керівник відділу технічної підтримки");
            var a = acting.create(userId.isBlank() ? null : Long.parseLong(userId.strip()), date(fromDate), date(toDate), note,
                    users.byUsername(principal.getName()));
            ua.supportstats.service.Audit.target(a.getId(), a.getUser().getDisplayName() + " · " + ua.supportstats.service.ActingHeadService.period(a), "/users#acting");
            flash.addFlashAttribute("success", "«" + a.getUser().getDisplayName() + "» виконуватиме обов'язки керівника відділу "
                    + ua.supportstats.service.ActingHeadService.period(a) + " і в цей період матиме права керівника.");
        } catch (NumberFormatException e) {
            flash.addFlashAttribute("error", "Оберіть менеджера");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users#acting";
    }

    @PostMapping("/users/acting/{id}/finish")
    public String finishActing(@PathVariable long id, Principal principal, RedirectAttributes flash) {
        try {
            if (!isHead(principal)) throw new IllegalArgumentException("Завершити виконання обов'язків може лише керівник відділу технічної підтримки");
            var a = acting.finish(id);
            ua.supportstats.service.Audit.target(id, a.getUser().getDisplayName(), "/users#acting");
            flash.addFlashAttribute("success", "Виконання обов'язків керівника «" + a.getUser().getDisplayName() + "» завершено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users#acting";
    }

    @PostMapping("/users/acting/{id}/delete")
    public String deleteActing(@PathVariable long id, Principal principal, RedirectAttributes flash) {
        try {
            if (!isHead(principal)) throw new IllegalArgumentException("Видаляти призначення може лише керівник відділу технічної підтримки");
            var a = acting.delete(id);
            ua.supportstats.service.Audit.target(id, a.getUser().getDisplayName(), "/users#acting");
            flash.addFlashAttribute("success", "Призначення «" + a.getUser().getDisplayName() + "» ("
                    + ua.supportstats.service.ActingHeadService.period(a) + ") видалено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/users#acting";
    }

    private static java.time.LocalDate date(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return java.time.LocalDate.parse(s.strip());
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("Невірна дата: " + s);
        }
    }
}
