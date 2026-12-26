package ua.supportstats.web;

import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

import ua.supportstats.domain.Source;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.ManagerNameService;
import ua.supportstats.service.People;

/** Варіанти для панелі фільтрів (джерела, канали, менеджери, категорії). */
@Component
public class FilterOptions {
    private final InteractionRepository interactions;
    private final CategoryRepository categories;
    private final ManagerNameService names;
    private final People people;
    private ua.supportstats.service.ShortCache cache = new ua.supportstats.service.ShortCache(0);

    @org.springframework.beans.factory.annotation.Autowired
    void setCache(ua.supportstats.service.ShortCache cache) {
        this.cache = cache;
    }

    public FilterOptions(InteractionRepository interactions, CategoryRepository categories, ManagerNameService names, People people) {
        this.interactions = interactions;
        this.categories = categories;
        this.names = names;
        this.people = people;
    }

    public void add(Model model) {
        model.addAttribute("sources", java.util.Arrays.stream(Source.values()).filter(s -> s != Source.EXCEL).toList());
        // канали й менеджери рахуються по всій таблиці звернень — тримаємо їх у короткому кеші
        model.addAttribute("channels", cache.get("filter.channels", interactions::distinctChannels));
        model.addAttribute("managers", cache.get("filter.managers", () -> names.filterOptions(people)));
        model.addAttribute("categories", categories.findAllByOrderByActiveDescNameAsc());
        model.addAttribute("unknownManagers", cache.get("filter.unknownManagers", names::unknownCount));
    }
}
