package ua.supportstats.web;

import java.security.Principal;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.service.UserService;

@Controller
public class AccountController {
    private final UserService users;

    public AccountController(UserService users) {
        this.users = users;
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/profile")
    public String profile() {
        return "profile";
    }

    @PostMapping("/profile/password")
    public String changePassword(@RequestParam String current, @RequestParam String password,
                                 @RequestParam String confirm, Principal principal, RedirectAttributes flash) {
        if (!password.equals(confirm)) {
            flash.addFlashAttribute("error", "Нові паролі не збігаються");
            return "redirect:/profile";
        }
        try {
            users.changeOwnPassword(principal.getName(), current, password);
            flash.addFlashAttribute("success", "Пароль змінено");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/profile";
    }
}
