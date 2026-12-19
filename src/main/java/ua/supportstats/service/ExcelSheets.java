package ua.supportstats.service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Спільні інструменти Excel для всіх розділів: однаковий вигляд файлів експорту
 * і читання цих самих файлів назад (колонки шукаються за назвою заголовка).
 */
public final class ExcelSheets {
    private ExcelSheets() {
    }

    /** Колонка: заголовок і ширина в символах. */
    public record Col(String title, int width) {
    }

    /** Аркуш для запису: значення — String, Number, Boolean, LocalDate, LocalDateTime або null. */
    public record SheetData(String name, List<Col> cols, List<Object[]> rows) {
    }

    /** Підсумок імпорту. */
    public record Report(int created, int updated, int skipped, List<String> errors) {
        public String summary() {
            List<String> p = new ArrayList<>();
            p.add("додано " + created);
            if (updated > 0) p.add("оновлено " + updated);
            if (skipped > 0) p.add("пропущено " + skipped);
            return "Імпорт завершено: " + String.join(", ", p) + ".";
        }
    }

    /** Збирач підсумку імпорту. */
    public static final class Counter {
        private int created, updated, skipped;
        private final List<String> errors = new ArrayList<>();

        public void created() { created++; }
        public void updated() { updated++; }
        /** Рядок уже є в програмі — не дублюємо. */
        public void same() { skipped++; }
        public void error(Line line, String message) {
            skipped++;
            String m = message == null ? "помилка" : message;
            if (m.length() > 1 && Character.isUpperCase(m.charAt(0)) && Character.isLowerCase(m.charAt(1))) {
                m = Character.toLowerCase(m.charAt(0)) + m.substring(1);
            }
            errors.add("Рядок " + line.number() + ": " + m);
        }
        public Report report() { return new Report(created, updated, skipped, List.copyOf(errors)); }
    }

    // ---------------------------------------------------------------- запис

    public static byte[] write(SheetData... sheets) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle head = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            head.setVerticalAlignment(VerticalAlignment.CENTER);
            CellStyle wrap = wb.createCellStyle();
            wrap.setWrapText(true);
            wrap.setVerticalAlignment(VerticalAlignment.TOP);
            CellStyle date = wb.createCellStyle();
            date.cloneStyleFrom(wrap);
            date.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy"));
            CellStyle dateTime = wb.createCellStyle();
            dateTime.cloneStyleFrom(wrap);
            dateTime.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy hh:mm"));

            for (SheetData sd : sheets) {
                Sheet sh = wb.createSheet(sd.name());
                Row h = sh.createRow(0);
                for (int i = 0; i < sd.cols().size(); i++) {
                    Cell c = h.createCell(i);
                    c.setCellValue(sd.cols().get(i).title());
                    c.setCellStyle(head);
                    sh.setColumnWidth(i, sd.cols().get(i).width() * 256);
                }
                int r = 1;
                for (Object[] values : sd.rows()) {
                    Row row = sh.createRow(r++);
                    for (int i = 0; i < values.length; i++) {
                        Object v = values[i];
                        if (v == null) continue;
                        Cell c = row.createCell(i);
                        c.setCellStyle(wrap);
                        switch (v) {
                            case Number n -> c.setCellValue(n.doubleValue());
                            case Boolean b -> c.setCellValue(b ? "Так" : "Ні");
                            case LocalDate d -> { c.setCellValue(d); c.setCellStyle(date); }
                            case LocalDateTime d -> { c.setCellValue(d); c.setCellStyle(dateTime); }
                            default -> c.setCellValue(v.toString());
                        }
                    }
                }
                sh.createFreezePane(0, 1);
                if (r > 1) sh.setAutoFilter(new CellRangeAddress(0, r - 1, 0, sd.cols().size() - 1));
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    // ---------------------------------------------------------------- читання

    /** Рядок файлу з доступом до значень за ключем колонки. */
    public static final class Line {
        private final int number;
        private final Row row;
        private final Map<String, Integer> cols;
        private static final DataFormatter FMT = new DataFormatter(Locale.forLanguageTag("uk"));

        Line(int number, Row row, Map<String, Integer> cols) {
            this.number = number;
            this.row = row;
            this.cols = cols;
        }

        public int number() { return number; }

        public boolean has(String key) { return cols.containsKey(key); }

        private Cell cell(String key) {
            Integer i = cols.get(key);
            return i == null ? null : row.getCell(i);
        }

        public String text(String key) {
            Cell c = cell(key);
            if (c == null) return "";
            if (c.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(c)) {
                double d = c.getNumericCellValue();
                if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
            }
            return FMT.formatCellValue(c).replace("\r\n", "\n").strip();
        }

        public LocalDateTime dateTime(String key) {
            Cell c = cell(key);
            if (c == null) return null;
            if (c.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(c)) return c.getLocalDateTimeCellValue();
            String t = text(key);
            if (t.isBlank()) return null;
            return parseDateTime(t);
        }

        public LocalDate date(String key) {
            LocalDateTime dt = dateTime(key);
            return dt == null ? null : dt.toLocalDate();
        }

        /** Ціле число ≥ 0; порожньо — 0. */
        public int integer(String key) {
            String t = text(key).replace(',', '.');
            if (t.isBlank()) return 0;
            try {
                double d = Double.parseDouble(t);
                if (d < 0 || d != Math.rint(d)) throw new NumberFormatException();
                return (int) d;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("«" + t + "» — має бути ціле число");
            }
        }

        /** «Так/Ні», «Активна/Вимкнена» тощо; порожньо — def. */
        public boolean yes(String key, boolean def) {
            String t = norm(text(key));
            if (t.isBlank()) return def;
            return switch (t) {
                case "так", "yes", "true", "1", "+", "активна", "активний", "увімкнено", "увімкнена" -> true;
                case "ні", "no", "false", "0", "-", "вимкнена", "вимкнений", "вимкнено" -> false;
                default -> throw new IllegalArgumentException("«" + text(key) + "» — вкажіть «Так» або «Ні»");
            };
        }

        boolean isEmpty() {
            for (String k : cols.keySet()) if (!text(k).isBlank()) return false;
            return true;
        }
    }

    /**
     * Читає перший аркуш, де в одному з перших 10 рядків є всі обов'язкові колонки.
     *
     * @param aliases ключ колонки → можливі назви заголовка
     */
    public static List<Line> read(InputStream in, Map<String, List<String>> aliases, Set<String> required) throws Exception {
        try (Workbook wb = WorkbookFactory.create(in)) {
            for (Sheet sheet : wb) {
                for (int r = sheet.getFirstRowNum(); r >= 0 && r <= Math.min(sheet.getLastRowNum(), sheet.getFirstRowNum() + 10); r++) {
                    Map<String, Integer> cols = detect(sheet.getRow(r), aliases);
                    if (!cols.keySet().containsAll(required)) continue;
                    List<Line> lines = new ArrayList<>();
                    for (int i = r + 1; i <= sheet.getLastRowNum(); i++) {
                        Row row = sheet.getRow(i);
                        if (row == null) continue;
                        Line l = new Line(i + 1, row, cols);
                        if (!l.isEmpty()) lines.add(l);
                    }
                    return lines;
                }
            }
        }
        List<String> names = new ArrayList<>();
        for (String k : required) names.add("«" + aliases.get(k).getFirst() + "»");
        throw new IllegalArgumentException("У файлі не знайдено рядка заголовків з колонками " + String.join(", ", names)
                + ". Завантажте шаблон (кнопка «Експорт») і заповніть його.");
    }

    static Map<String, Integer> detect(Row row, Map<String, List<String>> aliases) {
        Map<String, Integer> m = new HashMap<>();
        if (row == null) return m;
        DataFormatter f = new DataFormatter();
        for (Cell c : row) {
            String name = norm(f.formatCellValue(c));
            if (name.endsWith(":")) name = name.substring(0, name.length() - 1).strip();
            for (var e : aliases.entrySet()) {
                if (m.containsKey(e.getKey())) continue;
                for (String a : e.getValue()) {
                    if (norm(a).equals(name)) {
                        m.put(e.getKey(), c.getColumnIndex());
                        break;
                    }
                }
            }
        }
        return m;
    }

    public static String norm(String s) {
        if (s == null) return "";
        return s.replace('’', '\'').replace('`', '\'').replace('ʼ', '\'').replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
    }

    private static final List<DateTimeFormatter> DT = List.of(
            DateTimeFormatter.ofPattern("d.M.yyyy H:mm:ss"), DateTimeFormatter.ofPattern("d.M.yyyy H:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd H:mm:ss"), DateTimeFormatter.ofPattern("yyyy-MM-dd H:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'H:mm"), DateTimeFormatter.ofPattern("d.M.yy H:mm"));
    private static final List<DateTimeFormatter> D = List.of(
            DateTimeFormatter.ofPattern("d.M.yyyy"), DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("d/M/yyyy"), DateTimeFormatter.ofPattern("d.M.yy"));

    public static LocalDateTime parseDateTime(String text) {
        String t = text.strip();
        for (DateTimeFormatter f : DT) {
            try {
                return LocalDateTime.parse(t, f);
            } catch (DateTimeParseException ignored) {
            }
        }
        for (DateTimeFormatter f : D) {
            try {
                return LocalDate.parse(t, f).atStartOfDay();
            } catch (DateTimeParseException ignored) {
            }
        }
        throw new IllegalArgumentException("не вдалося розібрати дату «" + text + "» (формат 31.12.2026 або 31.12.2026 14:30)");
    }
}
