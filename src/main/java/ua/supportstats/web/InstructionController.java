package ua.supportstats.web;

import java.security.Principal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Instruction;
import ua.supportstats.service.InstructionService;
import ua.supportstats.service.UserService;

/**
 * «Робота з інструкціями для користувачів МІС». Переглядати, додавати й редагувати можуть усі користувачі,
 * видаляти — лише керівник відділу (закрито в SecurityConfig).
 */
@Controller
@RequestMapping("/instructions")
public class InstructionController {
    private final InstructionService service;
    private final UserService users;
    private final ZoneId zone;

    public InstructionController(InstructionService service, UserService users, AppProperties props) {
        this.service = service;
        this.users = users;
        this.zone = props.timeZone();
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String responsible,
                       @RequestParam(required = false) Long edit, Model model) {
        Long rid = id(responsible);
        List<Instruction> rows = service.list(q, rid);
        model.addAttribute("rows", rows);
        model.addAttribute("total", service.list("", null).size());
        model.addAttribute("q", q);
        model.addAttribute("responsible", responsible);
        model.addAttribute("people", service.responsibles());
        model.addAttribute("today", LocalDate.now(zone).toString());
        LocalDate monthAgo = LocalDate.now(zone).minusDays(30);
        model.addAttribute("recent", service.list("", null).stream().filter(i -> !i.getEditedOn().isBefore(monthAgo)).count());
        if (edit != null && !model.containsAttribute("draft")) {
            try {
                Instruction i = service.get(edit);
                Map<String, String> d = new LinkedHashMap<>();
                d.put("title", i.getTitle());
                d.put("url", i.getUrl());
                d.put("responsibleId", i.getResponsible() == null ? "" : String.valueOf(i.getResponsible().getId()));
                d.put("editedOn", i.getEditedOn().toString());
                d.put("esoz", i.getEsozRequirements());
                model.addAttribute("draft", d);
                model.addAttribute("editId", edit);
            } catch (IllegalArgumentException e) {
                model.addAttribute("error", e.getMessage());
            }
        } else if (edit != null) {
            model.addAttribute("editId", edit);
        }
        return "instructions/index";
    }

    @PostMapping
    public String save(@RequestParam(required = false) Long id, @RequestParam(defaultValue = "") String title,
                       @RequestParam(defaultValue = "") String url, @RequestParam(defaultValue = "") String responsibleId,
                       @RequestParam(defaultValue = "") String editedOn, @RequestParam(defaultValue = "") String esoz,
                       Principal principal, RedirectAttributes flash) {
        try {
            var f = new InstructionService.Form(title, url, id(responsibleId), date(editedOn), esoz);
            var before = id == null ? java.util.Map.<String, String>of() : snapshot(service.get(id));
            Instruction i = id == null ? service.create(f, users.byUsername(principal.getName())) : service.update(id, f);
            ua.supportstats.service.Audit.target(i.getId(), i.getTitle(), "");
            if (id != null) ua.supportstats.service.Audit.changes(before, snapshot(i));
            flash.addFlashAttribute("success", (id == null ? "Інструкцію додано: «" : "Зміни збережено: «") + i.getTitle() + "»");
            return "redirect:/instructions";
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            Map<String, String> d = new LinkedHashMap<>();
            d.put("title", title);
            d.put("url", url);
            d.put("responsibleId", responsibleId);
            d.put("editedOn", editedOn);
            d.put("esoz", esoz);
            flash.addFlashAttribute("draft", d);
            return "redirect:/instructions" + (id == null ? "#new" : "?edit=" + id + "#new");
        }
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes flash) {
        try {
            flash.addFlashAttribute("success", "Інструкцію видалено: «" + service.delete(id).getTitle() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/instructions";
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> export(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String responsible)
            throws Exception {
        return ExcelHttp.file("instruktsii_mis", service.export(q, id(responsible)), zone);
    }

    @PostMapping("/import")
    public String importFile(@RequestParam(required = false) MultipartFile file, Principal principal, RedirectAttributes flash) {
        var me = users.byUsername(principal.getName());
        ExcelHttp.importFile(file, flash, in -> service.importFile(in, me));
        return "redirect:/instructions";
    }

    private static Long id(String s) {
        try {
            return s == null || s.isBlank() ? null : Long.parseLong(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate date(String s) {
        try {
            return s.isBlank() ? null : LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Невірна дата: " + s);
        }
    }

    private static java.util.Map<String, String> snapshot(Instruction i) {
        return ua.supportstats.service.Audit.snapshot("Назва", i.getTitle(), "Посилання", i.getUrl(), "Відповідальний", i.getResponsibleLabel(),
                "Дата редагування", i.getEditedOn(), "Технічні вимоги ЕСОЗ", i.getEsozRequirements());
    }
}
