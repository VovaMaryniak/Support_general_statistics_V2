package ua.supportstats.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.AppUser;
import ua.supportstats.domain.Source;
import ua.supportstats.domain.SyncLog;
import ua.supportstats.integration.SyncScheduler;
import ua.supportstats.repo.SyncLogRepository;
import ua.supportstats.service.*;
import ua.supportstats.service.ExcelSheets.Col;
import ua.supportstats.service.ExcelSheets.SheetData;

/**
 * Статистика по чатах. Дані надходять автоматично (API і вебхуки), сторінка рахує їх наживо
 * і сама оновлюється. Jira та Outlook — лише для керівника і відповідальних за напрямок.
 */
@Controller
public class ChatStatsController {
    /** Стан підключення джерела: чи підключене API і коли востаннє надійшли дані. */
    public record SourceState(Source source, boolean connected, boolean polled, Instant updatedAt, boolean error) {
    }

    private final ChatStatsService stats;
    private DirectionService directions;

    @org.springframework.beans.factory.annotation.Autowired
    void setDirections(DirectionService d) {
        this.directions = d;
    }
    private final UserService users;
    private final SyncScheduler scheduler;
    private final SyncLogRepository logs;
    private final IntegrationState state;
    private final JsonData json;
    private final ZoneId zone;

    public ChatStatsController(ChatStatsService stats, UserService users, SyncScheduler scheduler, SyncLogRepository logs,
                               IntegrationState state, JsonData json, AppProperties props) {
        this.stats = stats;
        this.users = users;
        this.scheduler = scheduler;
        this.logs = logs;
        this.state = state;
        this.json = json;
        this.zone = props.timeZone();
    }

    @GetMapping("/chats")
    public String index(@RequestParam Map<String, String> params, Authentication auth, Model model) {
        Filters f = Filters.of(params, zone);
        List<Source> allowed = allowed(auth);
        Source selected = f.source();
        if (selected != null && !allowed.contains(selected)) {
            model.addAttribute("error", DirectionService.isDirection(selected)
                    ? "Статистику " + selected.getLabel() + " бачать лише керівник відділу та відповідальні за напрямок менеджери."
                    : "Це джерело не належить до статистики по чатах.");
            selected = null;
        }
        List<Source> sources = selected == null ? allowed : List.of(selected);
        List<Source> managerSources = managerSources(auth, sources);
        ChatStatsService.Stats s = stats.compute(f.from(), f.to(), sources, managerSources);
        model.addAttribute("managerSources", managerSources);

        Filters base = new Filters(f.from(), f.to(), selected, "", "", "", "", "", "");
        model.addAttribute("f", base);
        model.addAttribute("s", s);
        model.addAttribute("presets", Presets.build(base, zone));
        model.addAttribute("allowed", allowed);
        model.addAttribute("selected", selected);
        model.addAttribute("hidden", ChatStatsService.CHAT_SOURCES.stream().filter(x -> !allowed.contains(x)).toList());
        model.addAttribute("states", allowed.stream().map(this::state).toList());

        Map<String, Object> chart = new LinkedHashMap<>();
        chart.put("labels", s.days());
        chart.put("series", s.daily());
        chart.put("hours", s.byHour());
        model.addAttribute("chartJson", json.of(chart));
        return "chats/index";
    }

    @GetMapping("/chats/export.xlsx")
    public ResponseEntity<byte[]> export(@RequestParam Map<String, String> params, Authentication auth) throws Exception {
        Filters f = Filters.of(params, zone);
        List<Source> allowed = allowed(auth);
        List<Source> sources = f.source() != null && allowed.contains(f.source()) ? List.of(f.source()) : allowed;
        List<Source> managerSources = managerSources(auth, sources);
        ChatStatsService.Stats s = stats.compute(f.from(), f.to(), sources, managerSources);
        List<Object[]> bySource = new ArrayList<>();
        for (var r : s.bySource()) {
            bySource.add(new Object[]{r.source().getLabel(), r.n(), r.n() - r.unanswered(), r.unanswered(), r.chats(),
                    ChatStatsService.minutes(r.avgMinutes())});
        }
        List<Object[]> byChat = new ArrayList<>();
        for (var r : s.byChat()) {
            byChat.add(new Object[]{r.source().getLabel(), r.label().isBlank() ? "—" : r.label(), r.n(), r.unanswered(),
                    ChatStatsService.minutes(r.avgMinutes()), r.last() == null ? null : r.last().atZone(zone).toLocalDateTime()});
        }
        List<Object[]> byManager = new ArrayList<>();
        for (var r : s.byManager()) {
            byManager.add(new Object[]{r.label().isBlank() ? "Без відповідального" : r.label(),
                    managerSources.stream().map(Source::getLabel).collect(java.util.stream.Collectors.joining(", ")), r.n(), ChatStatsService.minutes(r.avgMinutes())});
        }
        List<Object[]> byDay = new ArrayList<>();
        for (int i = 0; i < s.days().size(); i++) {
            Object[] row = new Object[1 + s.daily().size()];
            row[0] = LocalDate.parse(s.days().get(i));
            for (int k = 0; k < s.daily().size(); k++) row[k + 1] = s.daily().get(k).data()[i];
            byDay.add(row);
        }
        List<Col> dayCols = new ArrayList<>(List.of(new Col("Дата", 12)));
        for (var se : s.daily()) dayCols.add(new Col(se.label(), 16));
        List<SheetData> sheets = new ArrayList<>(List.of(
                new SheetData("За джерелами", List.of(new Col("Джерело", 26), new Col("Звернень", 11), new Col("З відповіддю", 13),
                        new Col("Без відповіді", 13), new Col("Чатів", 9), new Col("Середня тривалість", 18)), bySource),
                new SheetData("За чатами", List.of(new Col("Джерело", 22), new Col("Чат / скринька / проєкт", 40), new Col("Звернень", 11),
                        new Col("Без відповіді", 13), new Col("Середня тривалість", 18), new Col("Остання активність", 18)), byChat),
                new SheetData("По днях", dayCols, byDay)));
        if (!managerSources.isEmpty()) {
            sheets.add(2, new SheetData("За менеджерами", List.of(new Col("Менеджер", 28), new Col("Джерела", 26),
                    new Col("Звернень", 11), new Col("Середня тривалість", 18)), byManager));
        }
        byte[] body = ExcelSheets.write(sheets.toArray(SheetData[]::new));
        return ExcelHttp.file("statystyka_chativ_" + f.from() + "_" + f.to(), body, zone);
    }

    /**
     * Розбивка «За менеджерами»: лише Jira та Outlook (месенджери — загальні чати) і лише для керівника відділу
     * та менеджерів, призначених відповідальними на сторінці «Напрямки звернень».
     */
    private List<Source> managerSources(Authentication auth, List<Source> sources) {
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        AppUser me = users.byUsername(auth.getName());
        if (!admin && (me == null || directions.directionsOf(me).isEmpty())) return List.of();
        return sources.stream().filter(DirectionService::isDirection).toList();
    }

    private List<Source> allowed(Authentication auth) {
        AppUser me = users.byUsername(auth.getName());
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return stats.allowedSources(me, admin);
    }

    private SourceState state(Source s) {
        boolean polled = SyncScheduler.isPolled(s);
        if (polled) {
            SyncLog last = logs.findFirstBySourceOrderByStartedAtDesc(s).orElse(null);
            Instant at = last == null ? null : (last.getFinishedAt() != null ? last.getFinishedAt() : last.getStartedAt());
            return new SourceState(s, scheduler.isEnabled(s), true, at, last != null && last.getStatus() == SyncLog.Status.ERROR);
        }
        return new SourceState(s, scheduler.isEnabled(s), false, state.lastEvent(s.name().toLowerCase()).orElse(null), false);
    }
}
