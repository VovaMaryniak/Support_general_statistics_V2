package ua.supportstats.web;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ua.supportstats.service.ExcelSheets;

/** Відповіді з файлами Excel і обробка завантаження файлу для імпорту. */
public final class ExcelHttp {
    private ExcelHttp() {
    }

    public static ResponseEntity<byte[]> file(String baseName, byte[] body, ZoneId zone) {
        String name = baseName + "_" + LocalDate.now(zone) + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }

    @FunctionalInterface
    public interface Importer {
        ExcelSheets.Report run(InputStream in) throws Exception;
    }

    /** Перевіряє файл, запускає імпорт і кладе підсумок у flash-повідомлення. */
    public static void importFile(MultipartFile file, RedirectAttributes flash, Importer importer) {
        String name = file == null || file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (file == null || file.isEmpty() || !(name.endsWith(".xlsx") || name.endsWith(".xls"))) {
            flash.addFlashAttribute("error", "Оберіть файл Excel (.xlsx або .xls)");
            return;
        }
        try (InputStream in = file.getInputStream()) {
            ExcelSheets.Report r = importer.run(in);
            if (r.created() + r.updated() == 0 && !r.errors().isEmpty()) {
                flash.addFlashAttribute("error", r.summary() + " Жоден рядок не імпортовано.");
            } else {
                flash.addFlashAttribute("success", r.summary());
            }
            if (!r.errors().isEmpty()) flash.addFlashAttribute("importErrors", r.errors());
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        } catch (Exception e) {
            flash.addFlashAttribute("error", "Не вдалося прочитати файл: це не схоже на коректний файл Excel");
        }
    }
}
