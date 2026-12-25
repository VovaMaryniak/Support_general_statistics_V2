package ua.supportstats.web;

import java.time.ZoneId;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Category;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.Filters;
import ua.supportstats.service.InteractionQueryService;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@Controller
@RequestMapping("/interactions")
public class InteractionController {
    private ua.supportstats.service.AuditService audit;

    @org.springframework.beans.factory.annotation.Autowired
    void setAudit(ua.supportstats.service.AuditService audit) {
        this.audit = audit;
    }

    static final int PAGE_SIZE = 50;

    private final InteractionQueryService query;
    private final InteractionRepository repo;
    private final CategoryRepository categories;
    private final ZoneId zone;
    private final int syncInterval;
    private FilterOptions filterOptions;
    private ua.supportstats.service.CallbackService callbacks;
    private SourceStates sourceStates;
    private ua.supportstats.service.BugService bugs;
    private ua.supportstats.service.DirectoryService directory;

    @org.springframework.beans.factory.annotation.Autowired
    void setDirectory(ua.supportstats.service.DirectoryService d) {
        this.directory = d;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setBugs(ua.supportstats.service.BugService b) {
        this.bugs = b;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setSourceStates(SourceStates s) {
        this.sourceStates = s;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setCallbacks(ua.supportstats.service.CallbackService c) {
        this.callbacks = c;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setFilterOptions(FilterOptions f) {
        this.filterOptions = f;
    }

    public InteractionController(InteractionQueryService query, InteractionRepository repo,
                                 CategoryRepository categories, AppProperties props) {
        this.query = query;
        this.repo = repo;
        this.categories = categories;
        this.zone = props.timeZone();
        this.syncInterval = props.sync().intervalMinutes();
    }

    @GetMapping
    public String list(@RequestParam Map<String, String> params, @RequestParam(defaultValue = "0") int page, Model model) {
        // Сторінка «Статистика дзвінків Binotel»: лише дзвінки, фільтр «Лінія» — за лінією Binotel
        Filters f = Filters.of(params, zone).withSource(null);
        Filters calls = f.withSource(Source.BINOTEL);
        Page<Interaction> result = query.page(calls, PageRequest.of(Math.max(page, 0), PAGE_SIZE,
                Sort.by(Sort.Direction.DESC, "createdAt")));
        model.addAttribute("f", f);
        model.addAttribute("page", result);
        model.addAttribute("callbacks", callbacks.of(result.getContent()));
        Map<Long, String> cardData = new java.util.HashMap<>();
        result.getContent().forEach(i -> cardData.put(i.getId(), Fmt.cardJson(i)));
        model.addAttribute("cardData", cardData);
        model.addAttribute("presets", Presets.build(f, zone));
        model.addAttribute("tabs", new String[][]{
                {"", "Усі"}, {"counted", "Враховані"}, {"missed", "Пропущені дзвінки"}, {"nocard", "Без картки"}});
        model.addAttribute("counts", Map.of(
                "", query.count(calls.withView("")), "counted", query.count(calls.withView("counted")),
                "missed", query.count(calls.withView("missed")), "nocard", query.count(calls.withView("nocard"))));
        filterOptions.add(model);
        // для швидкого заповнення картки збоку
        model.addAttribute("cardCategories", categories.findByActiveTrueOrderByName());
        model.addAttribute("orgOptions", directory == null ? java.util.List.of() : directory.names(ua.supportstats.domain.DirectoryItem.Kind.ORG));
        model.addAttribute("positionOptions", directory == null ? java.util.List.of() : directory.names(ua.supportstats.domain.DirectoryItem.Kind.POSITION));
        model.addAttribute("sources", null);
        model.addAttribute("lines", repo.distinctLines(Source.BINOTEL));
        var binotel = sourceStates.of(Source.BINOTEL);
        model.addAttribute("states", java.util.List.of(binotel));
        String every = Fmt.every(syncInterval);
        model.addAttribute("sourceHint", binotel.connected()
                ? "Дані про дзвінки надходять автоматично з API Binotel " + every + "."
                : "Щойно API Binotel підключать, дзвінки надходитимуть сюди автоматично " + every + ".");
        return "interactions/list";
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public String card(@PathVariable long id, @RequestParam(defaultValue = "") String back, Model model) {
        Interaction it = repo.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (it.getCategory() != null) it.getCategory().getName();
        model.addAttribute("it", it);
        model.addAttribute("manual", ManualCallController.isManual(it));
        model.addAttribute("orgOptions", directory == null ? java.util.List.of() : directory.names(ua.supportstats.domain.DirectoryItem.Kind.ORG));
        model.addAttribute("positionOptions", directory == null ? java.util.List.of() : directory.names(ua.supportstats.domain.DirectoryItem.Kind.POSITION));
        model.addAttribute("bugLinks", bugs.ofInteraction(it.getId()));
        model.addAttribute("bugsForLink", bugs.forLinking());
        model.addAttribute("callback", it.isMissedCall() ? callbacks.of(java.util.List.of(it)).get(it.getId()) : null);
        model.addAttribute("back", safeBack(back));
        var cats = new java.util.ArrayList<>(categories.findByActiveTrueOrderByName());
        if (it.getCategory() != null && !it.getCategory().isActive()) cats.add(0, it.getCategory());
        model.addAttribute("categories", cats);
        var history = repo.findAll(
                (root, q, cb) -> it.getCustomerPhone().isBlank() ? cb.disjunction()
                        : cb.and(cb.equal(root.get("customerPhone"), it.getCustomerPhone()), cb.notEqual(root.get("id"), it.getId())),
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
        history.forEach(h -> { if (h.getCategory() != null) h.getCategory().getName(); });
        if (audit != null) model.addAttribute("changes", audit.forEntity(ua.supportstats.service.AuditService.Module.INTERACTIONS, id, 10));
        model.addAttribute("history", history);
        return "interactions/card";
    }

    @PostMapping("/{id}")
    @Transactional
    public String save(@PathVariable long id,
                       @RequestParam(defaultValue = "") String question,
                       @RequestParam(defaultValue = "") String categoryId,
                       @RequestParam(defaultValue = "") String newCategory,
                       @RequestParam(defaultValue = "") String comment,
                       @RequestParam(defaultValue = "") String customerName,
                       @RequestParam(defaultValue = "") String customerOrg,
                       @RequestParam(defaultValue = "") String customerPosition,
                       @RequestParam(defaultValue = "") String back,
                       @RequestParam(defaultValue = "") String next,
                       org.springframework.security.core.Authentication auth,
                       RedirectAttributes flash) {
        Interaction it = apply(id, question, categoryId, newCategory, comment, customerName, customerOrg, customerPosition, auth);
        flash.addFlashAttribute("success", "Картку збережено");

        if (!next.isBlank()) {
            var nextCall = query.page(Filters.of(Map.of("from", "2000-01-01"), zone).withView("nocard"),
                    PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "createdAt")));
            if (nextCall.hasContent()) {
                return "redirect:/interactions/" + nextCall.getContent().get(0).getId() + "?back=" + urlEncode(safeBack(back));
            }
            flash.addFlashAttribute("success", "Картку збережено. Дзвінків без картки більше немає 🎉");
        }
        String b = safeBack(back);
        return "redirect:" + (b.isEmpty() ? "/interactions?view=nocard" : b);
    }

    /** Спільне збереження картки (повна сторінка і швидке заповнення зі списку). */
    private Interaction apply(long id, String question, String categoryId, String newCategory, String comment, String customerName,
                              String customerOrg, String customerPosition, org.springframework.security.core.Authentication auth) {
        Interaction it = repo.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        var before = cardSnapshot(it);
        it.setQuestion(cut(question, 2000));
        it.setComment(cut(comment, 4000));
        it.setCustomerName(cut(customerName, 300));
        it.setCustomerOrg(cut(customerOrg, 300));
        it.setCustomerPosition(cut(customerPosition, 200));
        Category category = null;
        boolean admin = auth.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
        if (admin && newCategory != null && !newCategory.isBlank()) {
            category = categories.findByNameIgnoreCase(newCategory.strip())
                    .orElseGet(() -> categories.save(new Category(newCategory.strip())));
        } else if (categoryId != null && !categoryId.isBlank()) {
            try {
                category = categories.findById(Long.parseLong(categoryId.strip())).orElse(null);
            } catch (NumberFormatException e) {
                category = null;
            }
        }
        it.setCategory(category);
        repo.flush();
        ua.supportstats.service.Audit.target(it.getId(), cardLabel(it), "/interactions/" + it.getId());
        ua.supportstats.service.Audit.changes(before, cardSnapshot(it));
        return it;
    }

    private static String cut(String s, int max) {
        String v = s == null ? "" : s.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    /** Швидке заповнення картки збоку списку: зберегти без перезавантаження сторінки (JSON). */
    @PostMapping(value = "/{id}/quick", produces = "application/json")
    @Transactional
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> quick(@PathVariable long id,
                                     @RequestParam(defaultValue = "") String question,
                                     @RequestParam(defaultValue = "") String categoryId,
                                     @RequestParam(defaultValue = "") String comment,
                                     @RequestParam(defaultValue = "") String customerName,
                                     @RequestParam(defaultValue = "") String customerOrg,
                                     @RequestParam(defaultValue = "") String customerPosition,
                                     org.springframework.security.core.Authentication auth) {
        Interaction it = apply(id, question, categoryId, "", comment, customerName, customerOrg, customerPosition, auth);
        Map<String, Object> r = new java.util.LinkedHashMap<>();
        r.put("ok", true);
        r.put("id", it.getId());
        r.put("question", it.getQuestion());
        r.put("comment", it.getComment());
        r.put("customerName", it.getCustomerName());
        r.put("customerOrg", it.getCustomerOrg());
        r.put("customerPosition", it.getCustomerPosition());
        r.put("categoryId", it.getCategory() == null ? "" : String.valueOf(it.getCategory().getId()));
        r.put("category", it.getCategory() == null ? "" : it.getCategory().getName());
        r.put("cardMissing", it.isCardMissing());
        return r;
    }

    private static java.util.Map<String, String> cardSnapshot(Interaction it) {
        return ua.supportstats.service.Audit.snapshot("Питання", it.getQuestion(), "Категорія", it.getCategory() == null ? "" : it.getCategory().getName(),
                "Коментар", it.getComment(), "ПІБ клієнта", it.getCustomerName(), "Заклад", it.getCustomerOrg(), "Посада", it.getCustomerPosition());
    }

    /** Підпис картки в історії: «Дзвінок · ПІБ / заклад / телефон». */
    static String cardLabel(Interaction it) {
        String who = !it.getCustomerName().isBlank() ? it.getCustomerName() : !it.getCustomerOrg().isBlank() ? it.getCustomerOrg()
                : ua.supportstats.service.Phones.pretty(it.getCustomerPhone());
        return it.getSource().getLabel() + (who == null || who.isBlank() ? "" : " · " + who);
    }

    /** Дозволяємо повертатися лише на внутрішні сторінки. */
    static String safeBack(String back) {
        if (back == null || back.isBlank()) return "";
        return back.startsWith("/") && !back.startsWith("//") ? back : "";
    }

    static String urlEncode(String s) {
        return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8);
    }
}
