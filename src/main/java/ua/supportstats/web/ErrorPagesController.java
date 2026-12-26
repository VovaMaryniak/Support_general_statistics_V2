package ua.supportstats.web;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import ua.supportstats.config.AppProperties;

/**
 * Сторінки помилок (401, 403, 404, 419, 422, 500, 501, 502, 503, 504): власний дизайн замість стандартної сторінки.
 * Для запитів із JavaScript (fetch, JSON) віддаємо коротку відповідь у JSON.
 */
@Controller
public class ErrorPagesController implements ErrorController {
    private static final Logger log = LoggerFactory.getLogger(ErrorPagesController.class);

    /** Опис помилки для сторінки. tone: info / warn / danger; retry — автоматично оновити сторінку через N секунд. */
    public record ErrorInfo(int code, String title, String text, List<String> tips, String art, String tone,
                            boolean login, boolean reload, int retry) {
    }

    static final Map<Integer, ErrorInfo> PAGES = new LinkedHashMap<>();

    static {
        put(new ErrorInfo(401, "Потрібно увійти", "Щоб переглянути цю сторінку, увійдіть у систему під своїм обліковим записом.",
                List.of("Натисніть «Увійти» і введіть логін та пароль.", "Якщо забули пароль — зверніться до керівника відділу технічної підтримки."),
                "lock", "info", true, false, 0));
        put(new ErrorInfo(403, "Немає доступу", "Ця дія або сторінка доступна лише керівнику відділу технічної підтримки.",
                List.of("Якщо доступ потрібен для роботи — попросіть керівника відділу.",
                        "Якщо ви керівник або в.о. керівника — вийдіть і увійдіть знову, щоб оновити права."),
                "shield", "warn", false, false, 0));
        put(new ErrorInfo(404, "Сторінку не знайдено", "Можливо, посилання застаріло, містить помилку або запис уже видалили.",
                List.of("Перевірте адресу в рядку браузера.", "Скористайтеся меню або пошуком на сторінці дзвінків чи чатів."),
                "compass", "info", false, false, 0));
        put(new ErrorInfo(419, "Сесія застаріла", "Сторінка була відкрита задовго, і з міркувань безпеки форму не прийнято. Ваші дані не збережено.",
                List.of("Скопіюйте введений текст, якщо він потрібен.", "Оновіть сторінку (або увійдіть знову) і повторіть дію."),
                "hourglass", "warn", true, true, 0));
        put(new ErrorInfo(422, "Дані не вдалося обробити", "Сервер отримав запит, але деякі значення заповнено некоректно.",
                List.of("Поверніться назад і перевірте поля форми: дати, числа, обов’язкові поля.",
                        "Якщо імпортуєте файл — перевірте, чи це правильний шаблон Excel."),
                "form", "warn", false, false, 0));
        put(new ErrorInfo(500, "Щось пішло не так", "На сервері сталася непередбачена помилка. Ми вже записали її в журнал.",
                List.of("Оновіть сторінку або спробуйте ще раз за хвилину.",
                        "Якщо повторюється — надішліть керівнику відділу код помилки нижче."),
                "bug", "danger", false, true, 0));
        put(new ErrorInfo(501, "Функцію ще не реалізовано", "Ця можливість поки що в розробці й незабаром з’явиться.",
                List.of("Скористайтеся іншими розділами програми.", "Ідеї та побажання передайте керівнику відділу."),
                "wrench", "info", false, false, 0));
        put(new ErrorInfo(502, "Сервер тимчасово не відповідає", "Проміжний сервер отримав некоректну відповідь. Зазвичай це минає за кілька секунд.",
                List.of("Сторінка оновиться автоматично.", "Якщо не допомагає кілька хвилин — повідомте керівника відділу."),
                "plug", "danger", false, true, 20));
        put(new ErrorInfo(503, "Сервіс тимчасово недоступний", "Програма запускається або оновлюється. Після простою безкоштовний сервер прокидається до хвилини.",
                List.of("Зачекайте — сторінка оновиться автоматично.", "Дані не втрачено: усе збережене залишилось на місці."),
                "cloud", "warn", false, true, 30));
        put(new ErrorInfo(504, "Сервер не встиг відповісти", "Запит виконувався занадто довго. Можливо, обрано великий період або зовнішній сервіс відповідає повільно.",
                List.of("Спробуйте ще раз або оберіть менший період.", "Сторінка оновиться автоматично."),
                "clock", "danger", false, true, 30));
    }

    private static void put(ErrorInfo i) {
        PAGES.put(i.code(), i);
    }

    static ErrorInfo info(int code) {
        ErrorInfo i = PAGES.get(code);
        if (i != null) return i;
        if (code >= 500) return new ErrorInfo(code, PAGES.get(500).title(), PAGES.get(500).text(), PAGES.get(500).tips(), "bug", "danger", false, true, 0);
        return new ErrorInfo(code, "Запит не виконано", "Сервер не зміг обробити цей запит.",
                List.of("Поверніться назад і спробуйте ще раз."), "compass", "warn", false, false, 0);
    }

    private final java.time.ZoneId zone;

    public ErrorPagesController(AppProperties props) {
        this.zone = props.timeZone();
    }

    @RequestMapping(value = "/error", produces = MediaType.TEXT_HTML_VALUE)
    public String errorHtml(HttpServletRequest req, HttpServletResponse res, Model model) {
        int code = status(req);
        res.setStatus(code);
        fill(model, code, req, logged(req, code));
        return "error";
    }

    @RequestMapping("/error")
    public ResponseEntity<Map<String, Object>> errorJson(HttpServletRequest req) {
        int code = status(req);
        ErrorInfo i = info(code);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", code);
        body.put("error", i.title());
        body.put("message", i.text());
        String id = logged(req, code);
        if (id != null) body.put("errorId", id);
        return ResponseEntity.status(code).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    /** Перегляд дизайну сторінок помилок (лише керівник). */
    @GetMapping("/errors/{code}")
    public String preview(@PathVariable int code, HttpServletRequest req, Model model) {
        fill(model, code, req, code >= 500 ? "PREVIEW" : null);
        model.addAttribute("preview", true);
        model.addAttribute("path", "/errors/" + code);
        model.addAttribute("codes", PAGES.keySet());
        return "error";
    }

    private void fill(Model model, int code, HttpServletRequest req, String errorId) {
        model.addAttribute("e", info(code));
        model.addAttribute("status", code);
        Object uri = req.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        model.addAttribute("path", uri == null ? req.getRequestURI() : uri.toString());
        model.addAttribute("errorId", errorId);
        model.addAttribute("time", ZonedDateTime.now(zone).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")));
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        model.addAttribute("signedIn", a != null && a.isAuthenticated() && !"anonymousUser".equals(a.getPrincipal()));
    }

    private static int status(HttpServletRequest req) {
        Object s = req.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int code = s instanceof Integer i ? i : 500;
        return code < 400 || code > 599 ? 500 : code;
    }

    /** Для 5xx — короткий код помилки, за яким її легко знайти в журналі. */
    private static String logged(HttpServletRequest req, int code) {
        if (code < 500) return null;
        Object existing = req.getAttribute("app.errorId");
        if (existing != null) return existing.toString();
        String id = Long.toString(ThreadLocalRandom.current().nextLong(36L * 36 * 36 * 36 * 36, 36L * 36 * 36 * 36 * 36 * 36), 36).toUpperCase();
        req.setAttribute("app.errorId", id);
        Object ex = req.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        log.error("Помилка {} [{}] на {}", code, id, req.getAttribute(RequestDispatcher.ERROR_REQUEST_URI), ex instanceof Throwable t ? t : null);
        return id;
    }
}
