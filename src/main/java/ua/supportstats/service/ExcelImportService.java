package ua.supportstats.service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Category;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.CategoryRepository;

/**
 * Імпорт чинного Excel-журналу дзвінків. Колонки шукаються за назвою в рядку заголовків.
 * Повторний імпорт того самого файлу не створює дублів: ID рядка — хеш його вмісту.
 */
@Service
public class ExcelImportService {

    public record Result(int created, int updated, int skipped, List<String> errors) {
    }

    static final Map<String, List<String>> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("date", List.of("дата", "дата дзвінка", "дата звернення", "дата та час", "дата і час"));
        ALIASES.put("time", List.of("час", "час дзвінка"));
        ALIASES.put("org", List.of("заклад", "організація", "клієнт", "компанія"));
        ALIASES.put("position", List.of("посада"));
        ALIASES.put("name", List.of("піб", "п.і.б.", "п.і.б", "прізвище ім'я", "контактна особа", "ім'я"));
        ALIASES.put("phone", List.of("номер телефону", "телефон", "номер", "тел."));
        ALIASES.put("manager", List.of("менеджер", "співробітник", "відповідальний"));
        ALIASES.put("question", List.of("питання", "суть звернення", "запит"));
        ALIASES.put("category", List.of("категорія", "тип звернення", "тема"));
        ALIASES.put("comment", List.of("коментар", "примітка", "коментарі"));
        // Колонки файлу експорту: дозволяють завантажити вивантаження назад і оновити наявні звернення
        ALIASES.put("source", List.of("джерело"));
        ALIASES.put("id", List.of("id"));
    }

    private static final List<DateTimeFormatter> DATE_TIME_FORMATS = List.of(
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"), DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("dd.MM.yyyy"), DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"), DateTimeFormatter.ofPattern("dd.MM.yy"));

    private final InteractionService interactions;
    private final ua.supportstats.repo.InteractionRepository interactionRepo;
    private final CategoryRepository categories;
    private final ZoneId zone;
    private final DataFormatter formatter = new DataFormatter(Locale.forLanguageTag("uk"));

    public ExcelImportService(InteractionService interactions, ua.supportstats.repo.InteractionRepository interactionRepo,
                              CategoryRepository categories, AppProperties props) {
        this.interactions = interactions;
        this.interactionRepo = interactionRepo;
        this.categories = categories;
        this.zone = props.timeZone();
    }

    static String norm(String s) {
        if (s == null) return "";
        return s.replace('’', '\'').replace('`', '\'').replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
    }

    public Result importCalls(InputStream in, LocalDate defaultDate) throws Exception {
        int created = 0, updated = 0, skipped = 0;
        List<String> errors = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(in)) {
            for (Sheet sheet : wb) {
                Map<String, Integer> cols = null;
                int headerRow = -1;
                for (int r = sheet.getFirstRowNum(); r <= Math.min(sheet.getLastRowNum(), sheet.getFirstRowNum() + 10); r++) {
                    Map<String, Integer> m = detectColumns(sheet.getRow(r));
                    if (m.containsKey("phone") || (m.containsKey("question") && m.containsKey("manager"))) {
                        cols = m;
                        headerRow = r;
                        break;
                    }
                }
                if (cols == null) continue;
                if (!cols.containsKey("date") && defaultDate == null) {
                    errors.add("Аркуш «" + sheet.getSheetName() + "»: немає колонки з датою (вкажіть дату для всіх рядків)");
                    continue;
                }
                for (int r = headerRow + 1; r <= sheet.getLastRowNum(); r++) {
                    Row row = sheet.getRow(r);
                    if (row == null || isEmpty(row)) continue;
                    String where = "«" + sheet.getSheetName() + "» рядок " + (r + 1);
                    try {
                        LocalDateTime local = cols.containsKey("date")
                                ? parseDate(row.getCell(cols.get("date")), cols.containsKey("time") ? row.getCell(cols.get("time")) : null)
                                : null;
                        if (local == null) {
                            if (defaultDate == null) {
                                skipped++;
                                errors.add(where + ": порожня дата");
                                continue;
                            }
                            local = defaultDate.atStartOfDay();
                        }
                        Instant createdAt = local.atZone(zone).toInstant();
                        Map<String, String> v = new HashMap<>();
                        for (String key : List.of("org", "position", "name", "manager", "question", "category", "comment")) {
                            v.put(key, cols.containsKey(key) ? text(row.getCell(cols.get(key))) : "");
                        }
                        String phone = cols.containsKey("phone") ? Phones.normalize(phoneValue(row.getCell(cols.get("phone")))) : "";
                        Category category = v.get("category").isBlank() ? null : category(v.get("category"));

                        // Рядок з файлу експорту (є «Джерело» та «ID»): оновлюємо те саме звернення
                        Source exported = cols.containsKey("source") && cols.containsKey("id")
                                ? sourceByLabel(text(row.getCell(cols.get("source")))) : null;
                        String exportedId = cols.containsKey("id") ? text(row.getCell(cols.get("id"))) : "";
                        if (exported != null && !exportedId.isBlank() && exported != Source.EXCEL) {
                            var found = interactionRepo.findBySourceAndExternalId(exported, exportedId);
                            if (found.isEmpty()) {
                                skipped++;
                                errors.add(where + ": звернення " + exported.getLabel() + " з ID " + exportedId + " не знайдено");
                                continue;
                            }
                            interactions.upsert(exported, exportedId, found.get().getCreatedAt(), it -> {
                                it.setCustomerOrg(v.get("org"));
                                it.setCustomerPosition(v.get("position"));
                                it.setCustomerName(v.get("name"));
                                if (!phone.isBlank()) it.setCustomerPhone(phone);
                                // ім'я не змінили у файлі — лишаємо прив'язку до користувача
                                if (!it.isMissedCall() && !v.get("manager").equals(it.getManager())) it.setManager(v.get("manager"));
                                it.setQuestion(v.get("question"));
                                it.setComment(v.get("comment"));
                                it.setCategory(category);
                            });
                            updated++;
                            continue;
                        }

                        String key = String.join("|", sheet.getSheetName(), createdAt.toString(), phone,
                                norm(v.get("org")), norm(v.get("position")), norm(v.get("name")), norm(v.get("manager")),
                                norm(v.get("question")), norm(v.get("comment")), norm(v.get("category")));
                        String excelId = exported == Source.EXCEL && !exportedId.isBlank() ? exportedId : sha1(key);
                        var res = interactions.upsert(Source.EXCEL, excelId, createdAt, it -> {
                            it.setChannel("Телефон (Excel)");
                            it.setDirection(Direction.IN);
                            it.setCustomerOrg(v.get("org"));
                            it.setCustomerPosition(v.get("position"));
                            it.setCustomerName(v.get("name"));
                            it.setCustomerPhone(phone);
                            it.setManager(v.get("manager"));
                            it.setQuestion(v.get("question"));
                            it.setComment(v.get("comment"));
                            it.setCategory(category);
                        });
                        if (res.created()) created++; else updated++;
                    } catch (Exception e) { // один поганий рядок не зупиняє імпорт
                        skipped++;
                        errors.add(where + ": " + e.getMessage());
                    }
                }
            }
        }
        return new Result(created, updated, skipped, errors);
    }

    private static Source sourceByLabel(String label) {
        String l = norm(label);
        for (Source s : Source.values()) if (norm(s.getLabel()).equals(l)) return s;
        return null;
    }

    private Category category(String name) {
        return categories.findByNameIgnoreCase(name.strip()).orElseGet(() -> categories.save(new Category(name.strip())));
    }

    Map<String, Integer> detectColumns(Row row) {
        Map<String, Integer> m = new HashMap<>();
        if (row == null) return m;
        for (Cell c : row) {
            String name = norm(text(c));
            if (name.endsWith(":")) name = name.substring(0, name.length() - 1);
            for (var e : ALIASES.entrySet()) {
                if (!m.containsKey(e.getKey()) && e.getValue().contains(name)) m.put(e.getKey(), c.getColumnIndex());
            }
        }
        return m;
    }

    private boolean isEmpty(Row row) {
        for (Cell c : row) if (!text(c).isBlank()) return false;
        return true;
    }

    private String text(Cell c) {
        return c == null ? "" : formatter.formatCellValue(c).strip();
    }

    private Object phoneValue(Cell c) {
        if (c == null) return "";
        if (c.getCellType() == CellType.NUMERIC) return c.getNumericCellValue();
        return text(c);
    }

    LocalDateTime parseDate(Cell dateCell, Cell timeCell) {
        if (dateCell == null || text(dateCell).isBlank()) return null;
        LocalDateTime dt;
        if (dateCell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(dateCell)) {
            dt = dateCell.getLocalDateTimeCellValue();
        } else {
            dt = parseDateText(text(dateCell));
        }
        if (timeCell != null && dt.toLocalTime().equals(LocalTime.MIDNIGHT) && !text(timeCell).isBlank()) {
            LocalTime t = null;
            if (timeCell.getCellType() == CellType.NUMERIC) {
                t = timeCell.getLocalDateTimeCellValue().toLocalTime();
            } else {
                for (String p : List.of("HH:mm:ss", "H:mm:ss", "HH:mm", "H:mm")) {
                    try {
                        t = LocalTime.parse(text(timeCell), DateTimeFormatter.ofPattern(p));
                        break;
                    } catch (DateTimeParseException ignored) {
                    }
                }
            }
            if (t != null) dt = dt.toLocalDate().atTime(t);
        }
        return dt;
    }

    static LocalDateTime parseDateText(String text) {
        for (DateTimeFormatter f : DATE_TIME_FORMATS) {
            try {
                return LocalDateTime.parse(text, f);
            } catch (DateTimeParseException ignored) {
            }
        }
        for (DateTimeFormatter f : DATE_FORMATS) {
            try {
                return LocalDate.parse(text, f).atStartOfDay();
            } catch (DateTimeParseException ignored) {
            }
        }
        throw new IllegalArgumentException("не вдалося розібрати дату «" + text + "»");
    }

    static String sha1(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(d);
    }
}
