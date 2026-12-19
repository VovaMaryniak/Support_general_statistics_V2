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
import ua.supportstats.domain.Interaction;
import ua.supportstats.repo.InteractionRepository;

@Service
public class ExcelExportService {
    private final StatsService stats;
    private final InteractionQueryService query;
    private final InteractionRepository repo;
    private final ZoneId zone;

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
            r = row(sum, r, bold, "Менеджер", "Звернень");
            for (var x : s.byManager()) r = row(sum, r, null, x.label().isBlank() ? "—" : x.label(), x.n());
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

            SXSSFSheet list = wb.createSheet("Звернення");
            List<String> headers = List.of("Дата і час", "Джерело", "Канал", "Чат / черга", "Напрям", "Статус", "Менеджер",
                    "Заклад", "Посада", "ПІБ", "Телефон", "Питання", "Категорія", "Коментар", "Тривалість, с", "ID", "Посилання");
            Row hr = list.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                Cell cell = hr.createCell(i);
                cell.setCellValue(headers.get(i));
                cell.setCellStyle(bold);
            }
            list.createFreezePane(0, 1);
            int rowNum = 1;
            for (Interaction it : repo.findAll(query.spec(f.withView("")), Sort.by("createdAt"))) {
                Row row = list.createRow(rowNum++);
                Cell dc = row.createCell(0);
                dc.setCellValue(it.getCreatedAt().atZone(zone).toLocalDateTime());
                dc.setCellStyle(dateStyle);
                String[] vals = {it.getSource().getLabel(), it.getChannel(), it.getChatId(), it.getDirection().getLabel(),
                        it.getStatusLabel(), it.getManager(), it.getCustomerOrg(), it.getCustomerPosition(), it.getCustomerName(),
                        it.getCustomerPhone(), it.getQuestion(), it.getCategory() == null ? "" : it.getCategory().getName(),
                        it.getComment()};
                for (int i = 0; i < vals.length; i++) row.createCell(i + 1).setCellValue(vals[i]);
                if (it.getDurationSec() != null) row.createCell(14).setCellValue(it.getDurationSec());
                row.createCell(15).setCellValue(it.getExternalId());
                row.createCell(16).setCellValue(it.getUrl());
            }
            widths(list, 17, 22, 22, 16, 10, 12, 18, 24, 16, 22, 15, 40, 18, 30, 12, 14, 30);
            wb.write(out);
            return out.toByteArray();
        }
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
