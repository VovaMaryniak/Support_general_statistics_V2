package ua.supportstats.service;

import java.io.ByteArrayOutputStream;
import java.time.ZoneId;
import java.util.List;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.Direction;
import ua.supportstats.domain.Interaction;
import ua.supportstats.domain.Source;
import ua.supportstats.repo.InteractionRepository;

@Service
public class ExcelExportService {
    private final StatsService stats;
    private final InteractionQueryService query;
    private final InteractionRepository repo;
    private final ZoneId zone;
    private CallbackService callbacks;

    @org.springframework.beans.factory.annotation.Autowired
    void setCallbacks(CallbackService c) {
        this.callbacks = c;
    }

    public ExcelExportService(StatsService stats, InteractionQueryService query, InteractionRepository repo, AppProperties props) {
        this.stats = stats;
        this.query = query;
        this.repo = repo;
        this.zone = props.timeZone();
    }

    @Transactional(readOnly = true)
    public byte[] export(Filters f) throws Exception {
        StatsService.Stats s = stats.compute(f);
        try (SXSSFWorkbook wb = new SXSSFWorkbook(500); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle bold = wb.createCellStyle();
            Font font = wb.createFont();
            font.setBold(true);
            bold.setFont(font);
            CellStyle dateStyle = wb.createCellStyle();
            dateStyle.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy hh:mm"));

            SXSSFSheet sum = wb.createSheet("Підсумок");
            int r = 0;
            r = row(sum, r, bold, "Період", f.from() + " – " + f.to());
            r = row(sum, r, null, "Усього звернень", s.total());
            r = row(sum, r, null, "Середньо на день", s.avgPerDay());
            r = row(sum, r, null, "Пропущені дзвінки", s.missed());
            r = row(sum, r, null, "Дзвінки без картки", s.withoutCard());
            r++;
            r = row(sum, r, bold, "Джерело", "Канал", "Чат / черга", "Звернень");
            for (var x : s.byChannelChat()) r = row(sum, r, null, x.extra(), x.label(), x.sub(), x.n());
            r++;
            r = row(sum, r, bold, "Дзвінки Binotel — менеджер", "Дзвінків");
            for (var x : s.byManager()) r = row(sum, r, null, x.label().isBlank() ? "—" : x.label(), x.n());
            r++;
            r = row(sum, r, bold, "Outlook і Jira — відповідальний", "Outlook", "Jira SD", "Разом");
            for (var x : s.responsible()) r = row(sum, r, null, x.label().isBlank() ? "Не призначено" : x.label(), x.outlook(), x.jira(), x.total());
            r++;
            r = row(sum, r, bold, "Чати — загально", "Звернень", "Чатів");
            for (var x : s.chats()) r = row(sum, r, null, x.label(), x.n(), x.chats());
            r++;
            r = row(sum, r, bold, "Категорія", "Звернень");
            for (var x : s.byCategory()) r = row(sum, r, null, x.label().isBlank() ? "Без категорії" : x.label(), x.n());
            widths(sum, 28, 28, 22, 12);

            SXSSFSheet days = wb.createSheet("По днях");
            Row h = days.createRow(0);
            int c = 0;
            h.createCell(c++).setCellValue("Дата");
            for (var series : s.daily()) h.createCell(c++).setCellValue(series.label());
            h.createCell(c++).setCellValue("Разом");
            h.createCell(c).setCellValue("Пропущені дзвінки");
            h.forEach(cell -> cell.setCellStyle(bold));
            for (int i = 0; i < s.dayLabels().size(); i++) {
                Row row = days.createRow(i + 1);
                row.createCell(0).setCellValue(s.dayLabels().get(i));
                long sumDay = 0;
                int col = 1;
                for (var series : s.daily()) {
                    long v = series.data().get(i);
                    sumDay += v;
                    row.createCell(col++).setCellValue(v);
                }
                row.createCell(col++).setCellValue(sumDay);
                row.createCell(col).setCellValue(s.missedDaily().get(i));
            }
            widths(days, 12, 18, 18, 18, 18, 18);

            if (f.source() == Source.BINOTEL) {
                callsSheet(wb, f, bold, dateStyle);
                wb.write(out);
                return out.toByteArray();
            }
            SXSSFSheet list = wb.createSheet("Звернення");
            List<String> headers = List.of("Дата і час", "Заклад", "ПІБ", "Посада", "Питання", "Коментар", "Категорія", "Менеджер",
                    "Телефон", "Джерело", "Канал", "Чат / черга", "Напрям", "Статус", "Тривалість, с", "ID", "Посилання",
                    "Після пропущеного");
            Row hr = list.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                Cell cell = hr.createCell(i);
                cell.setCellValue(headers.get(i));
                cell.setCellStyle(bold);
            }
            list.createFreezePane(0, 1);
            int rowNum = 1;
            List<Interaction> rows = repo.findAll(query.spec(f.withView("")), Sort.by("createdAt"));
            var cbs = callbacks.of(rows);
            java.time.format.DateTimeFormatter dtf = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
            for (Interaction it : rows) {
                Row row = list.createRow(rowNum++);
                Cell dc = row.createCell(0);
                dc.setCellValue(it.getCreatedAt().atZone(zone).toLocalDateTime());
                dc.setCellStyle(dateStyle);
                String[] vals = {it.getCustomerOrg(), it.getCustomerName(), it.getCustomerPosition(), it.getQuestion(),
                        it.getComment(), it.getCategory() == null ? "" : it.getCategory().getName(), it.isMissedCall() ? "" : it.getManager(),
                        it.getCustomerPhone(), it.getSource().getLabel(), it.getChannel(), it.getChatId(),
                        it.getDirection().getLabel(), it.getStatusLabel()};
                for (int i = 0; i < vals.length; i++) row.createCell(i + 1).setCellValue(vals[i]);
                if (it.getDurationSec() != null) row.createCell(14).setCellValue(it.getDurationSec());
                row.createCell(15).setCellValue(it.getExternalId());
                row.createCell(16).setCellValue(it.getUrl());
                if (cbs.containsKey(it.getId())) {
                    row.createCell(17).setCellValue(cbs.get(it.getId()).text(t -> t.atZone(zone).format(dtf)));
                }
            }
            widths(list, 17, 24, 22, 16, 40, 30, 18, 18, 15, 22, 22, 16, 10, 12, 12, 14, 30, 40);
            wb.write(out);
            return out.toByteArray();
        }
    }

    /** Експорт зі сторінки «Статистика дзвінків Binotel»: лише вхідні дзвінки й лише потрібні колонки. */
    private void callsSheet(SXSSFWorkbook wb, Filters f, CellStyle bold, CellStyle dateStyle) {
        SXSSFSheet list = wb.createSheet("Дзвінки");
        List<String> headers = List.of("Дата і час", "Заклад", "ПІБ", "Посада", "Питання", "Коментар", "Категорія", "Менеджер", "Телефон");
        Row hr = list.createRow(0);
        for (int i = 0; i < headers.size(); i++) {
            Cell cell = hr.createCell(i);
            cell.setCellValue(headers.get(i));
            cell.setCellStyle(bold);
        }
        list.createFreezePane(0, 1);
        int rowNum = 1;
        for (Interaction it : repo.findAll(query.spec(f.withView("")), Sort.by("createdAt"))) {
            if (it.getDirection() == Direction.OUT) continue; // передзвони клієнтам — не окремі дзвінки-звернення
            Row row = list.createRow(rowNum++);
            Cell dc = row.createCell(0);
            dc.setCellValue(it.getCreatedAt().atZone(zone).toLocalDateTime());
            dc.setCellStyle(dateStyle);
            String[] vals = {it.getCustomerOrg(), it.getCustomerName(), it.getCustomerPosition(), it.getQuestion(), it.getComment(),
                    it.getCategory() == null ? "" : it.getCategory().getName(), it.isMissedCall() ? "" : it.getManager(),
                    it.getCustomerPhone().isBlank() ? "" : Phones.pretty(it.getCustomerPhone())};
            for (int i = 0; i < vals.length; i++) row.createCell(i + 1).setCellValue(vals[i]);
        }
        widths(list, 17, 30, 24, 22, 40, 40, 26, 22, 18);
        wb.setSheetOrder("Дзвінки", 0); // список дзвінків — першим аркушем
        wb.setActiveSheet(0);
        wb.setSelectedTab(0);
    }

    private static int row(Sheet sh, int r, CellStyle firstStyle, Object... values) {
        Row row = sh.createRow(r);
        for (int i = 0; i < values.length; i++) {
            Cell c = row.createCell(i);
            Object v = values[i];
            if (v instanceof Number n) c.setCellValue(n.doubleValue()); else c.setCellValue(String.valueOf(v));
            if (firstStyle != null) c.setCellStyle(firstStyle);
        }
        return r + 1;
    }

    private static void widths(Sheet sh, int... chars) {
        for (int i = 0; i < chars.length; i++) sh.setColumnWidth(i, chars[i] * 256);
    }
}
