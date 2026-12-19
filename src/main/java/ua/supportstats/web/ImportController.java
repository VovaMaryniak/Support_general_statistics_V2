package ua.supportstats.web;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import ua.supportstats.service.ExcelImportService;

@Controller
@RequestMapping("/import")
public class ImportController {
    private final ExcelImportService importer;

    public ImportController(ExcelImportService importer) {
        this.importer = importer;
    }

    @GetMapping
    public String form() {
        return "import/form";
    }

    @PostMapping
    public String upload(@RequestParam("file") MultipartFile file,
                         @RequestParam(required = false) LocalDate defaultDate, Model model) {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (file.isEmpty() || !(name.toLowerCase().endsWith(".xlsx") || name.toLowerCase().endsWith(".xls"))) {
            model.addAttribute("error", "Оберіть файл Excel (.xlsx або .xls)");
            return "import/form";
        }
        try (var in = file.getInputStream()) {
            model.addAttribute("result", importer.importCalls(in, defaultDate));
            model.addAttribute("fileName", name);
        } catch (Exception e) {
            model.addAttribute("error", "Не вдалося прочитати файл: " + e.getMessage());
        }
        return "import/form";
    }

    @GetMapping("/template.xlsx")
    public ResponseEntity<byte[]> template() throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("Дзвінки");
            String[] headers = {"Дата", "Час", "Заклад", "Посада", "ПІБ", "Номер телефону", "Менеджер", "Питання", "Категорія", "Коментар"};
            CellStyle bold = wb.createCellStyle();
            Font f = wb.createFont();
            f.setBold(true);
            bold.setFont(f);
            Row h = sh.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                Cell c = h.createCell(i);
                c.setCellValue(headers[i]);
                c.setCellStyle(bold);
                sh.setColumnWidth(i, 18 * 256);
            }
            Row ex = sh.createRow(1);
            String[] sample = {"01.12.2026", "10:30", "Кафе «Ранок»", "Адміністратор", "Іван Мельник", "067 123 45 67",
                    "Олена Коваль", "Не друкує чек", "Налаштування", ""};
            for (int i = 0; i < sample.length; i++) ex.createCell(i).setCellValue(sample[i]);
            wb.write(out);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("shablon_dzvinkiv.xlsx").build().toString())
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .body(out.toByteArray());
        }
    }
}
