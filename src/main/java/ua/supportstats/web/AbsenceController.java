package ua.supportstats.web;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.domain.Absence;
import ua.supportstats.service.AbsenceService;
import ua.supportstats.service.UserService;

/** Керування: статуси відсутності менеджерів (вихідний, відпустка, відсутність у певний час). */
@Controller
@RequestMapping("/absences")
public class AbsenceController {
    private static final String[] MONTHS = {"Січень", "Лютий", "Березень", "Квітень", "Травень", "Червень",
            "Липень", "Серпень", "Вересень", "Жовтень", "Листопад", "Грудень"};

    private final AbsenceService service;
    private final UserService users;

    public AbsenceController(AbsenceService service, UserService users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String manager, @RequestParam(defaultValue = "") String month,
                       Model model) {
        YearMonth ym = parseMonth(month);
        Long managerId = manager.isBlank() ? null : parseLong(manager);
        model.addAttribute("statuses", service.statuses());
        model.addAttribute("rows", service.list(managerId, ym));
        model.addAttribute("managers", service.managers());
        model.addAttribute("types", Absence.Type.values());
        model.addAttribute("manager", manager);
        model.addAttribute("month", ym.toString());
        model.addAttribute("monthLabel", MONTHS[ym.getMonthValue() - 1] + " " + ym.getYear());
        model.addAttribute("prevMonth", ym.minusMonths(1).toString());
        model.addAttribute("nextMonth", ym.plusMonths(1).toString());
        model.addAttribute("thisMonth", YearMonth.now(service.zone()).toString());
        model.addAttribute("today", LocalDate.now(service.zone()).toString());
        return "absences/index";
    }

    @PostMapping
    public String create(@RequestParam(defaultValue = "") String userId, @RequestParam(defaultValue = "") String type,
                         @RequestParam(defaultValue = "") String fromDate, @RequestParam(defaultValue = "") String toDate,
                         @RequestParam(defaultValue = "") String fromTime, @RequestParam(defaultValue = "") String toTime,
                         @RequestParam(defaultValue = "") String comment, @RequestParam(defaultValue = "") String back,
                         Principal principal, RedirectAttributes flash) {
        try {
            Absence.Type t;
            try {
                t = Absence.Type.valueOf(type);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Оберіть статус");
            }
            if (userId.isBlank()) throw new IllegalArgumentException("Оберіть менеджера");
            var me = users.byUsername(principal.getName());
            Absence a = service.create(parseLong(userId), t, date(fromDate), date(toDate), dateTime(fromTime), dateTime(toTime),
                    comment, me == null ? principal.getName() : me.getDisplayName());
            flash.addFlashAttribute("success", a.getUser().getDisplayName() + ": «" + t.getLabel() + "» — " + service.period(a));
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            Map<String, String> draft = new LinkedHashMap<>();
            draft.put("userId", userId);
            draft.put("type", type);
            draft.put("fromDate", fromDate);
            draft.put("toDate", toDate);
            draft.put("fromTime", fromTime);
            draft.put("toTime", toTime);
            draft.put("comment", comment);
            flash.addFlashAttribute("draft", draft);
        }
        return "redirect:" + safeBack(back);
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, @RequestParam(defaultValue = "") String back, RedirectAttributes flash) {
        try {
            Absence a = service.delete(id);
            flash.addFlashAttribute("success", "Запис видалено: " + a.getUser().getDisplayName() + ", «" + a.getType().getLabel() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:" + safeBack(back);
    }

    private static String safeBack(String back) {
        return back.startsWith("/absences") && !back.startsWith("//") ? back : "/absences";
    }

    private YearMonth parseMonth(String s) {
        try {
            return s.isBlank() ? YearMonth.now(service.zone()) : YearMonth.parse(s);
        } catch (DateTimeParseException e) {
            return YearMonth.now(service.zone());
        }
    }

    private static LocalDate date(String s) {
        try {
            return s.isBlank() ? null : LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Невірна дата: " + s);
        }
    }

    private static LocalDateTime dateTime(String s) {
        try {
            return s.isBlank() ? null : LocalDateTime.parse(s.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Невірні дата й час: " + s);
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
