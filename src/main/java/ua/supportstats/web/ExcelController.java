package ua.supportstats.web;

import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.service.ExcelBlocksService;
import ua.supportstats.service.UserService;

/**
 * Експорт та імпорт Excel для розділів. Доступ — за шляхами в SecurityConfig:
 * /categories, /users, /absences, /directions, /sync — лише керівник відділу;
 * /workoffs — експорт усім, імпорт (POST) — керівник; /requests — усі (менеджер імпортує лише свої запити).
 */
@Controller
public class ExcelController {
    private final ExcelBlocksService excel;
    private final UserService users;
    private final ZoneId zone;

    public ExcelController(ExcelBlocksService excel, UserService users, AppProperties props) {
        this.excel = excel;
        this.users = users;
        this.zone = props.timeZone();
    }

    // ---- Категорії питань
    @GetMapping("/categories/export.xlsx")
    public ResponseEntity<byte[]> categories() throws Exception {
        return ExcelHttp.file("katehorii", excel.exportCategories(), zone);
    }

    @PostMapping("/categories/import")
    public String importCategories(@RequestParam(required = false) MultipartFile file, RedirectAttributes flash) {
        ExcelHttp.importFile(file, flash, excel::importCategories);
        return "redirect:/categories";
    }

    // ---- Користувачі
    @GetMapping("/users/export.xlsx")
    public ResponseEntity<byte[]> users() throws Exception {
        return ExcelHttp.file("korystuvachi", excel.exportUsers(), zone);
    }

    @PostMapping("/users/import")
    public String importUsers(@RequestParam(required = false) MultipartFile file, Authentication auth, RedirectAttributes flash) {
        ExcelHttp.importFile(file, flash, in -> excel.importUsers(in, auth.getName()));
        return "redirect:/users";
    }

    // ---- Відсутність менеджерів
    @GetMapping("/absences/export.xlsx")
    public ResponseEntity<byte[]> absences(@RequestParam(defaultValue = "") String manager,
                                           @RequestParam(defaultValue = "") String month) throws Exception {
        YearMonth ym;
        try {
            ym = month.isBlank() ? YearMonth.now(zone) : YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            ym = YearMonth.now(zone);
        }
        return ExcelHttp.file("vidsutnist_" + ym, excel.exportAbsences(id(manager), ym), zone);
    }

    @PostMapping("/absences/import")
    public String importAbsences(@RequestParam(required = false) MultipartFile file, Authentication auth, RedirectAttributes flash) {
        ExcelHttp.importFile(file, flash, in -> excel.importAbsences(in, author(auth)));
        return "redirect:/absences";
    }

    // ---- Відпрацювання
    @GetMapping("/workoffs/export.xlsx")
    public ResponseEntity<byte[]> workoffs(@RequestParam(defaultValue = "") String manager) throws Exception {
        return ExcelHttp.file("vidpratsiuvannia", excel.exportWorkoffs(id(manager)), zone);
    }

    @PostMapping("/workoffs/import")
    public String importWorkoffs(@RequestParam(required = false) MultipartFile file, Authentication auth, RedirectAttributes flash) {
        ExcelHttp.importFile(file, flash, in -> excel.importWorkoffs(in, author(auth)));
        return "redirect:/workoffs";
    }

    // ---- Запити до БА (експорт — у BaRequestController)
    @PostMapping("/requests/import")
    public String importRequests(@RequestParam(required = false) MultipartFile file, Authentication auth, RedirectAttributes flash) {
        AppUser me = users.byUsername(auth.getName());
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (me == null) {
            flash.addFlashAttribute("error", "Користувача не знайдено");
            return "redirect:/requests";
        }
        ExcelHttp.importFile(file, flash, in -> excel.importRequests(in, me, admin));
        return "redirect:/requests";
    }

    // ---- Напрямки звернень
    @GetMapping("/directions/export.xlsx")
    public ResponseEntity<byte[]> directions() throws Exception {
        return ExcelHttp.file("napriamky", excel.exportDirections(), zone);
    }

    @PostMapping("/directions/import")
    public String importDirections(@RequestParam(required = false) MultipartFile file, Authentication auth, RedirectAttributes flash) {
        ExcelHttp.importFile(file, flash, in -> excel.importDirections(in, author(auth)));
        return "redirect:/directions";
    }

    // ---- Журнал синхронізації
    @GetMapping("/sync/export.xlsx")
    public ResponseEntity<byte[]> syncLog() throws Exception {
        return ExcelHttp.file("synkhronizatsiia", excel.exportSyncLog(), zone);
    }

    private String author(Authentication auth) {
        AppUser u = users.byUsername(auth.getName());
        return u == null ? auth.getName() : u.getDisplayName();
    }

    private static Long id(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.parseLong(s.strip());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }
}
