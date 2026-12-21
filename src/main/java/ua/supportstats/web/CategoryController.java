package ua.supportstats.web;

import java.time.ZoneId;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.DirectoryItem;
import ua.supportstats.service.CategoryService;
import ua.supportstats.service.DirectoryService;

/**
 * Адміністрування довідників картки звернення (лише керівник відділу — SecurityConfig, /categories/**):
 * «Категорія звернення», «Категорія користувача» (?tab=positions), «Заклад, з якого звертаються» (?tab=orgs).
 */
@Controller
@RequestMapping("/categories")
public class CategoryController {
    private final CategoryService categories;
    private DirectoryService directory;
    private ZoneId zone = ZoneId.of("Europe/Kyiv");

    public CategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setDirectory(DirectoryService directory, AppProperties props) {
        this.directory = directory;
        this.zone = props.timeZone();
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String tab, @RequestParam(defaultValue = "") String q, Model model) {
        DirectoryItem.Kind kind = DirectoryItem.Kind.ofTab(tab);
        model.addAttribute("tab", kind == null ? "" : kind.getTab());
        model.addAttribute("kinds", DirectoryItem.Kind.values());
        model.addAttribute("categoryCount", categories.all().size());
        java.util.Map<String, Integer> sizes = new java.util.HashMap<>();
        for (DirectoryItem.Kind k : DirectoryItem.Kind.values()) sizes.put(k.getTab(), directory.all(k, "").size());
        model.addAttribute("sizes", sizes);
        if (kind == null) {
            model.addAttribute("rows", categories.all());
        } else {
            model.addAttribute("kind", kind);
            model.addAttribute("items", directory.all(kind, q));
            model.addAttribute("missing", directory.missingCount(kind));
            model.addAttribute("q", q.strip());
        }
        return "categories/index";
    }

    @PostMapping
    public String create(@RequestParam(defaultValue = "") String name, RedirectAttributes flash) {
        try {
            flash.addFlashAttribute("success", "Категорію «" + categories.create(name).getName() + "» додано");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/categories";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable long id, @RequestParam(defaultValue = "") String name,
                         @RequestParam(defaultValue = "false") boolean active, RedirectAttributes flash) {
        try {
            categories.update(id, name, active);
            flash.addFlashAttribute("success", "Зміни збережено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/categories";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes flash) {
        try {
            flash.addFlashAttribute("success", "Категорію «" + categories.delete(id) + "» видалено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/categories";
    }

    // ---------------------------------------------------------- Категорія користувача / Заклад

    @PostMapping("/dict/{tab}")
    public String createItem(@PathVariable String tab, @RequestParam(defaultValue = "") String name,
                             @RequestParam(defaultValue = "") String note, RedirectAttributes flash) {
        DirectoryItem.Kind kind = kind(tab);
        try {
            flash.addFlashAttribute("success", "Додано: «" + directory.create(kind, name, note).getName() + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            flash.addFlashAttribute("draft", java.util.Map.of("name", name, "note", note));
        }
        return "redirect:/categories?tab=" + kind.getTab();
    }

    @PostMapping("/dict/{tab}/{id}")
    public String updateItem(@PathVariable String tab, @PathVariable long id, @RequestParam(defaultValue = "") String name,
                             @RequestParam(defaultValue = "") String note, @RequestParam(defaultValue = "false") boolean active,
                             RedirectAttributes flash) {
        DirectoryItem.Kind kind = kind(tab);
        try {
            int renamed = directory.update(id, name, note, active);
            flash.addFlashAttribute("success", renamed > 0 ? "Зміни збережено. Назву оновлено у зверненнях: " + renamed : "Зміни збережено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/categories?tab=" + kind.getTab();
    }

    @PostMapping("/dict/{tab}/{id}/delete")
    public String deleteItem(@PathVariable String tab, @PathVariable long id, RedirectAttributes flash) {
        DirectoryItem.Kind kind = kind(tab);
        try {
            flash.addFlashAttribute("success", "Видалено з довідника: «" + directory.delete(id) + "»");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/categories?tab=" + kind.getTab();
    }

    @PostMapping("/dict/{tab}/fill")
    public String fill(@PathVariable String tab, RedirectAttributes flash) {
        DirectoryItem.Kind kind = kind(tab);
        int n = directory.fillFromInteractions(kind);
        flash.addFlashAttribute("success", n == 0 ? "Нових значень у зверненнях немає — довідник уже повний" : "Додано зі звернень: " + n);
        return "redirect:/categories?tab=" + kind.getTab();
    }

    @GetMapping("/dict/{tab}/export.xlsx")
    public ResponseEntity<byte[]> export(@PathVariable String tab) throws Exception {
        DirectoryItem.Kind kind = kind(tab);
        return ExcelHttp.file(kind == DirectoryItem.Kind.ORG ? "zaklady" : "katehorii_korystuvachiv", directory.export(kind), zone);
    }

    @PostMapping("/dict/{tab}/import")
    public String importFile(@PathVariable String tab, @RequestParam(required = false) MultipartFile file, RedirectAttributes flash) {
        DirectoryItem.Kind kind = kind(tab);
        ExcelHttp.importFile(file, flash, in -> directory.importFile(kind, in));
        return "redirect:/categories?tab=" + kind.getTab();
    }

    private static DirectoryItem.Kind kind(String tab) {
        DirectoryItem.Kind k = DirectoryItem.Kind.ofTab(tab);
        if (k == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        return k;
    }
}
