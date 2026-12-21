package ua.supportstats.web;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.CallStatus;
import ua.supportstats.domain.Category;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.DirectoryItem;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.AbsenceService;
import ua.supportstats.service.DirectoryService;
import ua.supportstats.service.InteractionService;
import ua.supportstats.service.Phones;
import ua.supportstats.service.UserService;

/**
 * Самостійне створення картки дзвінка (напр., клієнт зателефонував на мобільний або дзвінок не потрапив у Binotel).
 * Картка зберігається як дзвінок Binotel з каналом «Внесено вручну» і рахується в статистиці дзвінків.
 */
@Controller
@RequestMapping("/interactions")
public class ManualCallController {
    public static final String PREFIX = "manual-";
    public static final String CHANNEL = "Внесено вручну";

    private final InteractionService interactions;
    private final InteractionRepository repo;
    private final CategoryRepository categories;
    private final AbsenceService absences;
    private final UserService users;
    private final DirectoryService directory;
    private final ZoneId zone;

    public ManualCallController(InteractionService interactions, InteractionRepository repo, CategoryRepository categories,
                                AbsenceService absences, UserService users, DirectoryService directory, AppProperties props) {
        this.interactions = interactions;
        this.repo = repo;
        this.categories = categories;
        this.absences = absences;
        this.users = users;
        this.directory = directory;
        this.zone = props.timeZone();
    }

    @GetMapping("/new")
    public String form(Authentication auth, Model model) {
        AppUser me = users.byUsername(auth.getName());
        List<AppUser> managers = new ArrayList<>(absences.managers());
        if (me != null && managers.stream().noneMatch(m -> m.getId().equals(me.getId()))) managers.add(0, me);
        model.addAttribute("managers", managers);
        model.addAttribute("me", me);
        model.addAttribute("categories", categories.findByActiveTrueOrderByName());
        model.addAttribute("lines", repo.distinctLines(Source.BINOTEL).stream().filter(l -> !CHANNEL.equals(l)).toList());
        model.addAttribute("orgOptions", directory.names(DirectoryItem.Kind.ORG));
        model.addAttribute("positionOptions", directory.names(DirectoryItem.Kind.POSITION));
        model.addAttribute("now", LocalDateTime.now(zone).withSecond(0).withNano(0).toString());
        return "interactions/new";
    }

    @PostMapping("/new")
    @Transactional
    public String create(@RequestParam Map<String, String> p, Authentication auth, RedirectAttributes flash) {
        String v;
        try {
            AppUser me = users.byUsername(auth.getName());
            Instant at = parseTime(p.getOrDefault("createdAt", ""));
            String phone = Phones.normalize(p.getOrDefault("phone", "").strip());
            if (!phone.isEmpty() && (phone.length() < 9 || phone.length() > 15)) throw new IllegalArgumentException("Невірний номер телефону клієнта");
            String org = clean(p, "customerOrg", 300), name = clean(p, "customerName", 200), position = clean(p, "customerPosition", 200);
            String question = clean(p, "question", 4000), comment = clean(p, "comment", 4000);
            if (phone.isEmpty() && org.isEmpty() && name.isEmpty()) throw new IllegalArgumentException("Вкажіть телефон, заклад або ПІБ клієнта");
            if (question.isEmpty()) throw new IllegalArgumentException("Опишіть питання клієнта");
            AppUser manager = me;
            String managerId = p.getOrDefault("managerId", "");
            if (!managerId.isBlank()) {
                manager = absences.managers().stream().filter(m -> m.getId().toString().equals(managerId)).findFirst().orElse(me);
            }
            Category category = null;
            String categoryId = p.getOrDefault("categoryId", "");
            if (!categoryId.isBlank()) category = categories.findById(Long.parseLong(categoryId)).orElse(null);
            Integer duration = null;
            String min = p.getOrDefault("durationMin", "").strip();
            if (!min.isEmpty()) {
                try {
                    int m = Integer.parseInt(min);
                    if (m < 0 || m > 600) throw new NumberFormatException();
                    duration = m * 60;
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Тривалість — ціле число хвилин (0–600)");
                }
            }
            String line = clean(p, "line", 200);
            boolean outgoing = "OUT".equals(p.get("direction"));
            final AppUser mgr = manager;
            final Category cat = category;
            final Integer dur = duration;
            Interaction it = interactions.upsert(Source.BINOTEL, PREFIX + UUID.randomUUID(), at, i -> {
                i.setChannel(CHANNEL);
                i.setChatId(line);
                i.setDirection(outgoing ? Direction.OUT : Direction.IN);
                i.setStatus(CallStatus.ANSWERED);
                i.setCustomerPhone(phone);
                i.setCustomerOrg(org);
                i.setCustomerName(name);
                i.setCustomerPosition(position);
                i.setQuestion(question);
                i.setComment(comment);
                i.setCategory(cat);
                i.setDurationSec(dur);
                i.setManagerUser(mgr);
                i.setRawText("Картку створив(-ла) вручну: " + (me == null ? auth.getName() : me.getDisplayName()));
            }, null, true).interaction();
            flash.addFlashAttribute("success", "Картку звернення створено");
            return "redirect:/interactions/" + it.getId() + "?back=" + InteractionController.urlEncode("/interactions");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            flash.addFlashAttribute("draft", new LinkedHashMap<>(p));
            return "redirect:/interactions/new";
        }
    }

    /** Видалити картку, створену вручну: керівник відділу або менеджер цієї картки. */
    @PostMapping("/{id}/delete-manual")
    @Transactional
    public String delete(@PathVariable long id, Authentication auth, RedirectAttributes flash) {
        Interaction it = repo.findById(id).orElse(null);
        boolean admin = auth.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
        AppUser me = users.byUsername(auth.getName());
        if (it == null || !isManual(it)) {
            flash.addFlashAttribute("error", "Видалити можна лише картку, створену вручну");
            return "redirect:/interactions";
        }
        boolean own = me != null && it.getManagerUser() != null && it.getManagerUser().getId().equals(me.getId());
        if (!admin && !own) {
            flash.addFlashAttribute("error", "Видалити картку може керівник відділу або менеджер, вказаний у картці");
            return "redirect:/interactions/" + id;
        }
        repo.delete(it);
        flash.addFlashAttribute("success", "Картку видалено");
        return "redirect:/interactions";
    }

    public static boolean isManual(Interaction it) {
        return it.getExternalId() != null && it.getExternalId().startsWith(PREFIX);
    }

    private Instant parseTime(String s) {
        if (s.isBlank()) return Instant.now();
        try {
            LocalDateTime t = LocalDateTime.parse(s.strip());
            Instant at = t.atZone(zone).toInstant();
            if (at.isAfter(Instant.now().plusSeconds(3600)) || t.getYear() < 2000) throw new IllegalArgumentException("Невірні дата і час дзвінка");
            return at;
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Невірні дата і час дзвінка");
        }
    }

    private static String clean(Map<String, String> p, String key, int max) {
        String s = p.getOrDefault(key, "").strip();
        if (s.length() > max) throw new IllegalArgumentException("Задовгий текст (до " + max + " символів)");
        return key.equals("question") || key.equals("comment") ? s : s.replaceAll("\\s+", " ");
    }
}
