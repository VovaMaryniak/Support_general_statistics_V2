package ua.supportstats.service;

import java.text.Collator;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.domain.Category;
import ua.supportstats.repo.CategoryRepository;

/** Довідник категорій питань (керує адміністратор). */
@Service
public class CategoryService {
    public record Row(Category category, long used) {
    }

    private final CategoryRepository repo;

    public CategoryService(CategoryRepository repo) {
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public List<Row> all() {
        Map<Long, Long> used = new HashMap<>();
        for (Object[] r : repo.usageCounts()) used.put((Long) r[0], (Long) r[1]);
        Collator uk = Collator.getInstance(Locale.of("uk", "UA"));
        return repo.findAll().stream()
                .sorted(Comparator.comparing((Category c) -> !c.isActive()).thenComparing(Category::getName, uk))
                .map(c -> new Row(c, used.getOrDefault(c.getId(), 0L))).toList();
    }

    @Transactional
    public Category create(String name) {
        String n = clean(name);
        repo.findByNameIgnoreCase(n).ifPresent(c -> {
            throw new IllegalArgumentException("Категорія «" + c.getName() + "» вже існує"
                    + (c.isActive() ? "" : " (вимкнена — увімкніть її у списку)"));
        });
        return repo.save(new Category(n));
    }

    @Transactional
    public void update(long id, String name, boolean active) {
        Category c = get(id);
        String n = clean(name);
        repo.findByNameIgnoreCase(n).filter(o -> !o.getId().equals(id)).ifPresent(o -> {
            throw new IllegalArgumentException("Категорія «" + o.getName() + "» вже існує");
        });
        c.setName(n);
        c.setActive(active);
    }

    /** Видаляє категорію; у зверненнях вона стає порожньою. */
    @Transactional
    public String delete(long id) {
        Category c = get(id);
        repo.delete(c);
        return c.getName();
    }

    private Category get(long id) {
        return repo.findById(id).orElseThrow(() -> new IllegalArgumentException("Категорію не знайдено"));
    }

    private static String clean(String name) {
        String n = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Вкажіть назву категорії");
        if (n.length() > 200) throw new IllegalArgumentException("Назва задовга (максимум 200 символів)");
        return n;
    }
}
