package ua.supportstats.service;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import ua.supportstats.config.AppProperties;
import ua.supportstats.domain.BaRequest;

/** Вивантаження запитів до БА в Excel: повний список і підсумок по менеджерах. */
@Service
public class BaRequestExportService {
    private static final String[] HEAD = {"№", "Дата", "Заклад", "Від кого", "Запит", "Менеджер", "Статус", "Дата рішення", "Коментар до рішення"};
    private static final int[] WIDTHS = {6, 17, 32, 28, 60, 24, 14, 17, 40};

    private final ZoneId zone;

    public BaRequestExportService(AppProperties props) {
        this.zone = props.timeZone();
    }

    public byte[] export(List<BaRequest> rows) throws Exception {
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
            date.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy hh:mm"));

            Sheet sh = wb.createSheet("Запити");
            Row h = sh.createRow(0);
            for (int i = 0; i < HEAD.length; i++) {
                Cell c = h.createCell(i);
                c.setCellValue(HEAD[i]);
                c.setCellStyle(head);
                sh.setColumnWidth(i, WIDTHS[i] * 256);
            }
            int r = 1;
            for (BaRequest q : rows) {
                Row row = sh.createRow(r);
                text(row, 0, wrap).setCellValue(r);
                dateCell(row, 1, date, q.getCreatedAt());
                text(row, 2, wrap).setCellValue(q.getEstablishment());
                text(row, 3, wrap).setCellValue(q.getContactPerson());
                text(row, 4, wrap).setCellValue(q.getText());
                text(row, 5, wrap).setCellValue(q.getManager().getDisplayName());
                text(row, 6, wrap).setCellValue(q.getStatus().getLabel());
                dateCell(row, 7, date, q.getDecidedAt());
                text(row, 8, wrap).setCellValue(q.getDecisionComment());
                r++;
            }
            sh.createFreezePane(0, 1);
            if (r > 1) sh.setAutoFilter(new CellRangeAddress(0, r - 1, 0, HEAD.length - 1));

            // Підсумок: менеджер × статус
            Sheet sum = wb.createSheet("Підсумок");
            Row sh0 = sum.createRow(0);
            String[] sumHead = {"Менеджер", "Усього", "На розгляді", "Прийнято", "Відхилено"};
            for (int i = 0; i < sumHead.length; i++) {
                Cell c = sh0.createCell(i);
                c.setCellValue(sumHead[i]);
                c.setCellStyle(head);
                sum.setColumnWidth(i, (i == 0 ? 30 : 14) * 256);
            }
            Map<String, long[]> by = new LinkedHashMap<>();
            long[] total = new long[4];
            for (BaRequest q : rows) {
                long[] v = by.computeIfAbsent(q.getManager().getDisplayName(), k -> new long[4]);
                int idx = q.getStatus().ordinal() + 1;
                v[0]++; v[idx]++;
                total[0]++; total[idx]++;
            }
            int sr = 1;
            for (var e : by.entrySet()) sumRow(sum, sr++, e.getKey(), e.getValue(), null);
            sumRow(sum, sr, "Разом", total, head);

            wb.write(out);
            return out.toByteArray();
        }
    }

    private static Cell text(Row row, int col, CellStyle style) {
        Cell c = row.createCell(col);
        c.setCellStyle(style);
        return c;
    }

    private void dateCell(Row row, int col, CellStyle style, Instant i) {
        Cell c = text(row, col, style);
        if (i != null) c.setCellValue(LocalDateTime.ofInstant(i, zone));
    }

    private static void sumRow(Sheet sh, int r, String label, long[] v, CellStyle style) {
        Row row = sh.createRow(r);
        Cell c = row.createCell(0);
        c.setCellValue(label);
        if (style != null) c.setCellStyle(style);
        for (int i = 0; i < 4; i++) {
            Cell x = row.createCell(i + 1);
            x.setCellValue(v[i]);
            if (style != null) x.setCellStyle(style);
        }
    }
}
