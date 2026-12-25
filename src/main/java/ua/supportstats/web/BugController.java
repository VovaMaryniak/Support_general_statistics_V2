package ua.supportstats.web;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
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
import ua.supportstats.domain.Bug;
import ua.supportstats.domain.BugClient;
import ua.supportstats.service.BugService;
import ua.supportstats.service.UserService;

/**
 * «Баги та фідбек клієнтам». Переглядати, додавати баги й клієнтів і позначати фідбек можуть усі;
 * видаляти баг — лише керівник відділу (SecurityConfig), прибирати клієнта — керівник або той, хто додав.
 */
@Controller
@RequestMapping("/bugs")
public class BugController {
    private ua.supportstats.service.AuditService audit;

    @org.springframework.beans.factory.annotation.Autowired
    void setAudit(ua.supportstats.service.AuditService audit) {
        this.audit = audit;
    }

    private final BugService service;
    private final UserService users;
    private final ZoneId zone;

    public BugController(BugService service, UserService users, AppProperties props) {
        this.service = service;
        this.users = users;
        this.zone = props.timeZone();
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String view, @RequestParam(defaultValue = "") String q, Model model) {
        if (!view.matches("|active|feedback|done")) view = "";
        model.addAttribute("rows", service.list(view, q));
        model.addAttribute("counts", service.counts());
        model.addAttribute("summary", service.summary());
        model.addAttribute("view", view);
        model.addAttribute("q", q);
        model.addAttribute("tabs", new String[][]{{"", "Усі"}, {"active", "Ще не виправлені"}, {"feedback", "Потрібен фідбек"},
                {"done", "Усім повідомлено"}});
        return "bugs/index";
    }

    @PostMapping
    public String create(@RequestParam(defaultValue = "") String title, @RequestParam(defaultValue = "") String description,
                         @RequestParam(defaultValue = "") String trackerUrl, Authentication auth, RedirectAttributes flash) {
        try {
            Bug b = service.create(new BugService.BugForm(title, description, trackerUrl), users.byUsername(auth.getName()));
            flash.addFlashAttribute("success", "Баг додано. Тепер додайте клієнтів, які з ним зверталися.");
            return "redirect:/bugs/" + b.getId();
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            flash.addFlashAttribute("draft", Map.of("title", title, "description", description, "trackerUrl", trackerUrl));
            return "redirect:/bugs#new";
        }
    }

    @GetMapping("/{id}")
    public String card(@PathVariable long id, @RequestParam(defaultValue = "false") boolean edit, Model model, RedirectAttributes flash) {
        Bug b;
        try {
            b = service.get(id);
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/bugs";
        }
        model.addAttribute("b", b);
        model.addAttribute("edit", edit);
        model.addAttribute("channels", BugService.CHANNELS);
        model.addAttribute("sources", java.util.Arrays.stream(ua.supportstats.domain.Source.values())
                .filter(s -> s != ua.supportstats.domain.Source.EXCEL).map(ua.supportstats.domain.Source::getLabel).toList());
        model.addAttribute("statuses", Bug.Status.values());
        model.addAttribute("today", LocalDate.now(zone).toString());
        Map<Long, String> messages = new LinkedHashMap<>();
        b.getClients().forEach(c -> messages.put(c.getId(), BugService.message(b, c)));
        model.addAttribute("messages", messages);
        model.addAttribute("sample", BugService.message(b, b.getClients().isEmpty() ? null : b.getClients().get(0)));
        if (audit != null) model.addAttribute("changes", audit.forEntity(ua.supportstats.service.AuditService.Module.BUGS, b.getId(), 10));
        return "bugs/card";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable long id, @RequestParam(defaultValue = "") String title,
                         @RequestParam(defaultValue = "") String description, @RequestParam(defaultValue = "") String trackerUrl,
                         RedirectAttributes flash) {
        try {
            Bug old = service.get(id);
            var before = ua.supportstats.service.Audit.snapshot("Назва", old.getTitle(), "Опис", old.getDescription(), "Посилання на задачу", old.getTrackerUrl());
            Bug nb = service.update(id, new BugService.BugForm(title, description, trackerUrl));
            mark(nb);
            ua.supportstats.service.Audit.changes(before, ua.supportstats.service.Audit.snapshot("Назва", nb.getTitle(), "Опис", nb.getDescription(), "Посилання на задачу", nb.getTrackerUrl()));
            flash.addFlashAttribute("success", "Зміни збережено");
            return "redirect:/bugs/" + id;
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/bugs/" + id + "?edit=true";
        }
    }

    @PostMapping("/{id}/status")
    public String status(@PathVariable long id, @RequestParam String status, @RequestParam(required = false) String fixNote,
                         RedirectAttributes flash) {
        try {
            Bug old = service.get(id);
            var before = ua.supportstats.service.Audit.snapshot("Статус", old.getStatus().getLabel(), "Що виправлено", old.getFixNote());
            Bug b = service.status(id, Bug.Status.valueOf(status), fixNote);
            mark(b);
            ua.supportstats.service.Audit.changes(before, ua.supportstats.service.Audit.snapshot("Статус", b.getStatus().getLabel(), "Що виправлено", b.getFixNote()));
            flash.addFlashAttribute("success", b.getStatus() == Bug.Status.FIXED
                    ? (b.getPendingCount() > 0 ? "Баг виправлено. Повідомте клієнтів: " + b.getPendingCount() + " — нижче готовий текст повідомлення."
                    : "Баг позначено виправленим")
                    : "Статус: " + b.getStatus().getLabel());
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage().startsWith("No enum") ? "Невідомий статус" : e.getMessage());
        }
        return "redirect:/bugs/" + id;
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes flash) {
        try {
            flash.addFlashAttribute("success", "Баг видалено: «" + service.delete(id).getTitle() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/bugs";
    }

    @PostMapping("/{id}/clients")
    public String addClient(@PathVariable long id, @RequestParam(defaultValue = "") String org, @RequestParam(defaultValue = "") String name,
                            @RequestParam(defaultValue = "") String position, @RequestParam(defaultValue = "") String phone,
                            @RequestParam(defaultValue = "") String contact, @RequestParam(defaultValue = "") String channel,
                            @RequestParam(defaultValue = "") String reportedOn, @RequestParam(defaultValue = "") String note,
                            Authentication auth, RedirectAttributes flash) {
        try {
            LocalDate d = reportedOn.isBlank() ? null : LocalDate.parse(reportedOn);
            service.addClient(id, new BugService.ClientForm(org, name, position, phone, contact, channel,
                    d == null ? null : d.atStartOfDay(zone).toInstant(), note), users.byUsername(auth.getName()));
            flash.addFlashAttribute("success", "Клієнта додано");
        } catch (DateTimeParseException e) {
            flash.addFlashAttribute("error", "Невірна дата звернення");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/bugs/" + id + "#clients";
    }

    /** З картки звернення: «Клієнт звертався з багом». */
    @PostMapping("/link")
    public String link(@RequestParam long interactionId, @RequestParam(defaultValue = "") String bugId,
                       @RequestParam(defaultValue = "") String newTitle, @RequestParam(defaultValue = "") String back,
                       Authentication auth, RedirectAttributes flash) {
        var me = users.byUsername(auth.getName());
        try {
            long bid;
            if (!newTitle.isBlank()) bid = service.create(new BugService.BugForm(newTitle, "", ""), me).getId();
            else if (!bugId.isBlank()) bid = Long.parseLong(bugId);
            else throw new IllegalArgumentException("Оберіть баг або вкажіть назву нового");
            var c = service.addFromInteraction(bid, interactionId, me);
            mark(c.getBug());
            flash.addFlashAttribute("success", "Клієнта додано до бага «" + c.getBug().getTitle() + "» — після виправлення його буде видно у списку на фідбек");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        String b = InteractionController.safeBack(back);
        return "redirect:/interactions/" + interactionId + (b.isEmpty() ? "" : "?back=" + InteractionController.urlEncode(b));
    }

    @PostMapping("/clients/{cid}/notified")
    public String notified(@PathVariable long cid, @RequestParam(defaultValue = "true") boolean done,
                           @RequestParam(defaultValue = "") String state, @RequestParam(defaultValue = "") String note,
                           @RequestParam(defaultValue = "") String via, Authentication auth, RedirectAttributes flash) {
        try {
            BugClient.FeedbackState st;
            try {
                st = state.isBlank() ? (done ? BugClient.FeedbackState.DONE : BugClient.FeedbackState.NONE) : BugClient.FeedbackState.valueOf(state);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Невідомий стан фідбеку");
            }
            var c = service.feedback(cid, st, via, note, users.byUsername(auth.getName()));
            mark(c.getBug());
            flash.addFlashAttribute("success", switch (st) {
                case DONE -> "Позначено: фідбек надано — " + c.getGreetingName();
                case NO_ANSWER -> "Позначено: не додзвонились до клієнта (" + c.getAttemptsText() + ") — " + c.getGreetingName();
                case WAITING -> "Позначено: очікуємо фідбек — " + c.getGreetingName();
                case NONE -> "Позначку фідбеку знято";
            });
            return "redirect:/bugs/" + c.getBug().getId() + "#clients";
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/bugs";
        }
    }

    @PostMapping("/{id}/notify-all")
    public String notifyAll(@PathVariable long id, @RequestParam(defaultValue = "") String via, Authentication auth,
                            RedirectAttributes flash) {
        try {
            int n = service.notifyAll(id, via, users.byUsername(auth.getName()));
            flash.addFlashAttribute("success", n == 0 ? "Усім клієнтам уже повідомлено" : "Позначено фідбек для клієнтів: " + n);
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/bugs/" + id + "#clients";
    }

    @PostMapping("/clients/{cid}/delete")
    public String removeClient(@PathVariable long cid, Authentication auth, RedirectAttributes flash) {
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        try {
            var c = service.removeClient(cid, users.byUsername(auth.getName()), admin);
            mark(c.getBug());
            flash.addFlashAttribute("success", "Клієнта прибрано зі списку");
            return "redirect:/bugs/" + c.getBug().getId() + "#clients";
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/bugs";
        }
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "") String view, @RequestParam(defaultValue = "") String q)
            throws Exception {
        return ExcelHttp.file("bagy_ta_fidbek", service.export(view, q), zone);
    }

    @PostMapping("/import")
    public String importFile(@RequestParam(required = false) MultipartFile file, Authentication auth, RedirectAttributes flash) {
        var me = users.byUsername(auth.getName());
        ExcelHttp.importFile(file, flash, in -> service.importFile(in, me));
        return "redirect:/bugs";
    }

    /** Підпис бага в історії змін. */
    private static void mark(Bug b) {
        ua.supportstats.service.Audit.target(b.getId(), b.getTitle(), "/bugs/" + b.getId());
    }
}
