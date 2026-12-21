package ua.supportstats.web;

import java.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.domain.Workoff;
import ua.supportstats.service.AbsenceService;
import ua.supportstats.service.UserService;
import ua.supportstats.service.WorkoffService;

/**
 * «Відпрацювання та напрацювання» менеджерів технічної підтримки: два підрозділи (?tab=overtime — напрацювання). Переглядати можуть усі,
 * вносити й видаляти записи — лише керівник відділу (POST закрито в SecurityConfig).
 */
@Controller
@RequestMapping("/workoffs")
public class WorkoffController {
    private final WorkoffService service;
    private final AbsenceService absences;
    private final UserService users;

    public WorkoffController(WorkoffService service, AbsenceService absences, UserService users) {
        this.service = service;
        this.absences = absences;
        this.users = users;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String manager, @RequestParam(defaultValue = "") String tab,
                       Principal principal, Model model) {
        Long managerId = manager.isBlank() ? null : parseLong(manager);
        boolean ot = "overtime".equals(tab);
        String section = ot ? "overtime" : "workoff";
        List<WorkoffService.Balance> balances = ot ? service.overtimeBalances() : service.balances();
        var me = users.byUsername(principal.getName());
        model.addAttribute("tab", ot ? "overtime" : "");
        model.addAttribute("ot", ot);
        model.addAttribute("balances", balances);
        model.addAttribute("rows", service.list(managerId, section));
        model.addAttribute("managers", absences.managers());
        model.addAttribute("kinds", java.util.Arrays.stream(Workoff.Kind.values()).filter(k -> k.getSection().equals(section)).toList());
        model.addAttribute("totalAvailable", WorkoffService.hm(balances.stream().mapToInt(WorkoffService.Balance::available).sum()));
        model.addAttribute("withOvertime", balances.stream().filter(WorkoffService.Balance::hasOvertime).count());
        model.addAttribute("manager", manager);
        model.addAttribute("managerName", balances.stream().filter(b -> b.user().getId().equals(managerId))
                .map(b -> b.user().getDisplayName()).findFirst().orElse(null));
        model.addAttribute("today", LocalDate.now(absences.zone()).toString());
        model.addAttribute("totalRemaining", WorkoffService.hm(balances.stream().mapToInt(WorkoffService.Balance::remaining).sum()));
        model.addAttribute("withDebt", balances.stream().filter(WorkoffService.Balance::hasDebt).count());
        model.addAttribute("myBalance", balances.stream().filter(b -> me != null && b.user().getId().equals(me.getId())).findFirst().orElse(null));
        return "workoffs/index";
    }

    @PostMapping
    public String create(@RequestParam(defaultValue = "") String userId, @RequestParam(defaultValue = "") String kind,
                         @RequestParam(defaultValue = "") String date, @RequestParam(defaultValue = "") String hours,
                         @RequestParam(defaultValue = "") String minutes, @RequestParam(defaultValue = "") String comment,
                         @RequestParam(defaultValue = "") String back, Principal principal, RedirectAttributes flash) {
        try {
            Workoff.Kind k;
            try {
                k = Workoff.Kind.valueOf(kind);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Оберіть тип запису");
            }
            if (userId.isBlank()) throw new IllegalArgumentException("Оберіть менеджера");
            var me = users.byUsername(principal.getName());
            if (!back.contains("tab=overtime") && k.isOvertime()) back = "/workoffs?tab=overtime";
            Workoff w = service.create(parseLong(userId), k, parseDate(date), parseInt(hours), parseInt(minutes), comment, me);
            flash.addFlashAttribute("success", w.getUser().getDisplayName() + ": «" + k.getLabel() + "» — "
                    + WorkoffService.hm(w.getMinutes()) + " (" + w.getDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")) + ")");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("userId", userId);
            draft.put("kind", kind);
            draft.put("date", date);
            draft.put("hours", hours);
            draft.put("minutes", minutes);
            draft.put("comment", comment);
            flash.addFlashAttribute("draft", draft);
        }
        return "redirect:" + safeBack(back);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, @RequestParam(defaultValue = "") String back, RedirectAttributes flash) {
        try {
            Workoff w = service.delete(id);
            flash.addFlashAttribute("success", "Запис видалено: " + w.getUser().getDisplayName() + ", «"
                    + w.getKind().getLabel() + "», " + WorkoffService.hm(w.getMinutes()));
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + safeBack(back);
    }

    private static String safeBack(String back) {
        return back.startsWith("/workoffs") && !back.startsWith("//") ? back : "/workoffs";
    }

    private static LocalDate parseDate(String s) {
        try {
            return s.isBlank() ? null : LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Невірна дата: " + s);
        }
    }

    private static int parseInt(String s) {
        if (s.isBlank()) return 0;
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Кількість часу має бути цілим числом");
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
