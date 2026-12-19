package ua.supportstats;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import ua.supportstats.domain.Interaction;
import ua.supportstats.repo.CategoryRepository;
import ua.supportstats.repo.InteractionRepository;
import ua.supportstats.service.ExcelImportService;

class ExcelImportTest extends IntegrationTestBase {
    @Autowired ExcelImportService importer;
    @Autowired InteractionRepository repo;
    @Autowired CategoryRepository categories;

    byte[] file() throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("Дзвінки");
            sh.createRow(0).createCell(0).setCellValue("Журнал дзвінків");
            String[] h = {"Дата", "Заклад", "Посада", "ПІБ", "Номер телефону", "Менеджер", "Питання", "Категорія", "Коментар"};
            Row hr = sh.createRow(1);
            for (int i = 0; i < h.length; i++) hr.createCell(i).setCellValue(h[i]);

            CellStyle ds = wb.createCellStyle();
            ds.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy hh:mm"));
            Row r1 = sh.createRow(2);
            Cell d = r1.createCell(0);
            d.setCellValue(LocalDateTime.of(2026, 12, 1, 10, 30));
            d.setCellStyle(ds);
            String[] v1 = {"Кафе", "Адмін", "Іван", "067 123 45 67", "Олена", "Друк", "Налаштування", ""};
            for (int i = 0; i < v1.length; i++) r1.createCell(i + 1).setCellValue(v1[i]);

            Row r2 = sh.createRow(3);
            r2.createCell(0).setCellValue("02.12.2026");
            String[] v2 = {"Бар", "Власник", "Петро", "", "Андрій", "Оплата", "Оплата", "терміново"};
            for (int i = 0; i < v2.length; i++) r2.createCell(i + 1).setCellValue(v2[i]);
            r2.createCell(4).setCellValue(671112233d);

            sh.createRow(4);
            Row bad = sh.createRow(5);
            bad.createCell(0).setCellValue("кривий");
            bad.createCell(1).setCellValue("Бар");
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void importIsIdempotent() throws Exception {
        byte[] f = file();
        var r1 = importer.importCalls(new ByteArrayInputStream(f), null);
        var r2 = importer.importCalls(new ByteArrayInputStream(f), null);
        assertThat(r1.created()).isEqualTo(2);
        assertThat(r1.skipped()).isEqualTo(1);
        assertThat(r1.errors()).anyMatch(e -> e.contains("рядок 6"));
        assertThat(r2.created()).isZero();
        assertThat(r2.updated()).isEqualTo(2);
        assertThat(repo.count()).isEqualTo(2);
        assertThat(categories.count()).isEqualTo(2);

        Interaction ivan = repo.findAll().stream().filter(i -> i.getCustomerName().equals("Іван")).findFirst().orElseThrow();
        assertThat(ivan.getCustomerPhone()).isEqualTo("380671234567");
        assertThat(ivan.getCreatedAt().atZone(ZoneId.of("Europe/Kyiv")).getHour()).isEqualTo(10);
        Interaction petro = repo.findAll().stream().filter(i -> i.getCustomerName().equals("Петро")).findFirst().orElseThrow();
        assertThat(petro.getCustomerPhone()).isEqualTo("380671112233");
    }
}
