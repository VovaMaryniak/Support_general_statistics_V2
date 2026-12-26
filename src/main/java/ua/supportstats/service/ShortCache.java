package ua.supportstats.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Короткий кеш (за замовчуванням 30 с) для важких довідників, які показуються на кожній сторінці
 * (варіанти фільтрів: канали, менеджери). Зменшує кількість запитів до бази.
 */
@Component
public class ShortCache {
    private record Entry(Object value, long until) {
    }

    private final ConcurrentHashMap<String, Entry> map = new ConcurrentHashMap<>();
    private final long ttlMillis;

    public ShortCache(@Value("${app.cache-seconds:30}") long seconds) {
        this.ttlMillis = Math.max(0, seconds) * 1000;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Supplier<T> loader) {
        if (ttlMillis == 0) return loader.get();
        long now = System.currentTimeMillis();
        Entry e = map.get(key);
        if (e != null && e.until() > now) return (T) e.value();
        T v = loader.get();
        map.put(key, new Entry(v, now + ttlMillis));
        return v;
    }

    /** Скинути кеш (після змін менеджерів, імпорту тощо). */
    public void clear() {
        map.clear();
    }
}
