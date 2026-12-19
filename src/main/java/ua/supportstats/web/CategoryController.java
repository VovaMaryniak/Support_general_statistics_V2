package ua.supportstats.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.service.CategoryService;

/** Адміністрування: довідник категорій питань. */
@Controller
@RequestMapping("/categories")
public class CategoryController {
    private final CategoryService categories;

    public CategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("rows", categories.all());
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
}
