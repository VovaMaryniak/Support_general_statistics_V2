package ua.supportstats.web;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.repo.SyncLogRepository;
import ua.supportstats.service.*;

@Controller
public class DashboardController {
    private final StatsService stats;
    private final InteractionQueryService query;
    private final ExcelExportService export;
    private final InteractionRepository interactions;
    private final CategoryRepository categories;
    private final SyncLogRepository syncLogs;
    private final JsonData json;
    private final ZoneId zone;

    public DashboardController(StatsService stats, InteractionQueryService query, ExcelExportService export,
                               InteractionRepository interactions, CategoryRepository categories,
                               SyncLogRepository syncLogs, JsonData json, AppProperties props) {
        this.stats = stats;
        this.query = query;
        this.export = export;
        this.interactions = interactions;
        this.categories = categories;
        this.syncLogs = syncLogs;
        this.json = json;
        this.zone = props.timeZone();
    }

    static void addFilterOptions(Model model, InteractionRepository interactions, CategoryRepository categories) {
        model.addAttribute("sources", Source.values());
        model.addAttribute("channels", interactions.distinctChannels());
        model.addAttribute("managers", interactions.distinctManagers());
        model.addAttribute("categories", categories.findAllByOrderByActiveDescNameAsc());
    }

    @GetMapping("/")
    public String index(@RequestParam Map<String, String> params, Model model) {
        Filters f = Filters.of(params, zone);
        StatsService.Stats s = stats.compute(f);
        model.addAttribute("f", f);
        model.addAttribute("s", s);
        model.addAttribute("presets", Presets.build(f, zone));
        model.addAttribute("noCard", query.page(f.withView("nocard"),
                PageRequest.of(0, 8, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent());
        addFilterOptions(model, interactions, categories);

        Map<String, Object> chart = new LinkedHashMap<>();
        chart.put("labels", s.dayLabels());
        chart.put("series", s.daily());
        chart.put("missed", s.missedDaily());
        chart.put("bySource", s.bySource());
        model.addAttribute("chartJson", json.of(chart));

        Map<String, Object> sync = new LinkedHashMap<>();
        for (Source src : new Source[]{Source.JIRA, Source.BINOTEL}) {
            syncLogs.findFirstBySourceOrderByStartedAtDesc(src).ifPresent(l -> sync.put(src.getLabel(), l));
        }
        model.addAttribute("lastSyncs", sync);
        return "dashboard";
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(@RequestParam Map<String, String> params) throws Exception {
        Filters f = Filters.of(params, zone);
        byte[] body = export.export(f);
        String name = "zvernennia_" + f.from() + "_" + f.to() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }
}
