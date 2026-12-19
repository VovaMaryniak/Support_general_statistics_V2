package ua.supportstats.service;

import java.util.*;

import org.springframework.stereotype.Service;

import ua.supportstats.domain.AppUser;
import ua.supportstats.repo.AppUserRepository;

/**
 * Підписи людей для списків і звітів. У системі можуть бути двоє людей з однаковим ПІБ —
 * тоді до імені додається логін: «Оксана Кожушко (okh)».
 */
@Service
public class People {
    private final AppUserRepository users;

    public People(AppUserRepository users) {
        this.users = users;
    }

    /** id користувача → підпис. */
    public Map<Long, String> labels() {
        List<AppUser> all = users.findAllByOrderByUsername();
        Map<String, Integer> same = new HashMap<>();
        for (AppUser u : all) same.merge(key(u), 1, Integer::sum);
        Map<Long, String> m = new HashMap<>();
        for (AppUser u : all) m.put(u.getId(), same.get(key(u)) > 1 ? u.getDisplayName() + " (" + u.getUsername() + ")" : u.getDisplayName());
        return m;
    }

    public String label(AppUser u) {
        if (u == null) return "";
        return labels().getOrDefault(u.getId(), u.getDisplayName());
    }

    /**
     * Користувач за текстом з файлу: логін, підпис «ПІБ (логін)» або ПІБ. Однакові ПІБ дозволені:
     * якщо так звуть кількох, береться активний менеджер (точніше — вкажіть «ПІБ (логін)», як в експорті).
     *
     * @throws IllegalArgumentException якщо не знайдено
     */
    public AppUser find(String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").strip();
        if (t.isEmpty()) throw new IllegalArgumentException("не вказано менеджера");
        List<AppUser> all = users.findAllByOrderByUsername();
        for (AppUser u : all) if (u.getUsername().equalsIgnoreCase(t)) return u;
        if (t.endsWith(")") && t.contains("(")) {
            String login = t.substring(t.lastIndexOf('(') + 1, t.length() - 1).strip();
            for (AppUser u : all) if (u.getUsername().equalsIgnoreCase(login)) return u;
        }
        List<AppUser> byName = all.stream().filter(u -> u.getDisplayName().equalsIgnoreCase(t)).toList();
        if (!byName.isEmpty()) {
            return byName.stream().sorted(java.util.Comparator
                            .comparing((AppUser u) -> !(u.isEnabled() && u.getRole() == AppUser.Role.USER))
                            .thenComparing(AppUser::getId))
                    .findFirst().orElseThrow();
        }
        throw new IllegalArgumentException("користувача «" + text + "» не знайдено");
    }

    private static String key(AppUser u) {
        return u.getDisplayName().toLowerCase(Locale.ROOT);
    }
}
