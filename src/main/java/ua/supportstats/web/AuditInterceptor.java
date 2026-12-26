package ua.supportstats.web;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.FlashMap;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.support.RequestContextUtils;

import ua.supportstats.domain.AppUser;
import ua.supportstats.service.Audit;
import ua.supportstats.service.AuditService;
import ua.supportstats.service.AuditService.Action;
import ua.supportstats.service.AuditService.Module;
import ua.supportstats.service.UserService;

/**
 * Історія змін: після кожної успішної дії (POST) у будь-якому модулі записує, хто, коли і що зробив.
 * Опис береться з повідомлення, яке бачить користувач («Картку збережено», «Клієнта додано»…), подробиці —
 * з {@link Audit}. Особисті «Закладки та нагадування» не записуються.
 */
@Component
public class AuditInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(AuditInterceptor.class);
    private static final Pattern ENTITY_LINK = Pattern.compile("^/(bugs|interactions)/(\\d+)");
    private static final Pattern NUM = Pattern.compile("^\\d+$");

    private final AuditService audit;
    private final UserService users;

    private ua.supportstats.service.LoginGuard guard;

    @org.springframework.beans.factory.annotation.Autowired
    void setGuard(ua.supportstats.service.LoginGuard guard) {
        this.guard = guard;
    }

    public AuditInterceptor(AuditService audit, UserService users) {
        this.audit = audit;
        this.users = users;
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        if (!"POST".equals(req.getMethod()) || ex != null || res.getStatus() >= 400 || req.getAttribute(Audit.SKIP) != null) return;
        String uri = req.getRequestURI().substring(req.getContextPath().length());
        Module module = Module.ofPath(uri);
        if (module == null) return;
        try {
            FlashMap flash = RequestContextUtils.getOutputFlashMap(req);
            Object success = flash.get("success");
            if (success == null && flash.get("error") != null) return; // дія не вдалася

            String[] parts = uri.replaceFirst("^/", "").split("/");
            Action action = action(parts, req);
            Long entityId = null;
            String label = "", link = "";
            if (req.getAttribute(Audit.TARGET) instanceof Audit.Target t) {
                entityId = t.id();
                label = t.label();
                link = t.link();
            } else {
                String location = res.getHeader("Location");
                if (location != null) {
                    location = location.replaceFirst("^https?://[^/]+", "");
                    Matcher m = ENTITY_LINK.matcher(location);
                    if (m.find()) {
                        entityId = Long.parseLong(m.group(2));
                        link = "/" + m.group(1) + "/" + m.group(2);
                    }
                }
                if (entityId == null && parts.length > 1 && NUM.matcher(parts[1]).matches()) entityId = Long.parseLong(parts[1]);
            }
            @SuppressWarnings("unchecked")
            List<String> details = req.getAttribute(Audit.CHANGES) instanceof List<?> l ? (List<String>) l : List.of();
            String message = success != null ? success.toString() : defaultMessage(action, flash);
            Authentication a = SecurityContextHolder.getContext().getAuthentication();
            AppUser user = a == null ? null : users.byUsername(a.getName());
            audit.log(user, a == null ? "" : a.getName(), module, action, entityId, label, link, message, details, ip(req));
        } catch (RuntimeException e) {
            log.warn("Не вдалося записати історію змін для {}: {}", uri, e.toString());
        }
    }

    static Action action(String[] parts, HttpServletRequest req) {
        String last = parts[parts.length - 1];
        boolean hasId = req.getParameter("id") != null && !req.getParameter("id").isBlank();
        if (last.startsWith("delete")) return Action.DELETE;
        if (last.equals("import") || parts[0].equals("import")) return Action.IMPORT;
        if (last.equals("status") || last.equals("notified") || last.equals("notify-all")) return Action.STATUS;
        if (parts.length == 1) return hasId ? Action.UPDATE : Action.CREATE;
        if (last.equals("new") || last.equals("clients") || last.equals("members") || last.equals("link")
                || (parts.length == 3 && parts[1].equals("dict"))) return Action.CREATE;
        if (NUM.matcher(last).matches() || last.equals("quick") || last.equals("password") || last.equals("settings") || last.equals("move") || last.equals("bind"))
            return Action.UPDATE;
        return Action.ACTION;
    }

    private static String defaultMessage(Action action, Map<String, Object> flash) {
        if (flash.get("importErrors") instanceof List<?> l && !l.isEmpty()) return "Імпорт з помилками: " + l.size() + " рядків не імпортовано";
        return switch (action) {
            case CREATE -> "Запис додано";
            case UPDATE -> "Зміни збережено";
            case DELETE -> "Запис видалено";
            case STATUS -> "Статус змінено";
            case IMPORT -> "Імпорт виконано";
            default -> "Дію виконано";
        };
    }

    public static String ip(HttpServletRequest req) {
        String f = req.getHeader("X-Forwarded-For");
        return f != null && !f.isBlank() ? f.split(",")[0].strip() : req.getRemoteAddr();
    }

    // ------------------------------------------------------------ входи в систему

    @EventListener
    public void onLogin(InteractiveAuthenticationSuccessEvent e) {
        if (e.getGeneratedBy() != UsernamePasswordAuthenticationFilter.class) return; // «запам’ятати мене» не записуємо
        if (guard != null) guard.succeeded(e.getAuthentication().getName());
        try {
            AppUser u = users.byUsername(e.getAuthentication().getName());
            audit.log(u, e.getAuthentication().getName(), Module.AUTH, Action.LOGIN, null, "", "", "Вхід у систему", List.of(), currentIp());
        } catch (RuntimeException ex) {
            log.warn("Не вдалося записати вхід: {}", ex.toString());
        }
    }

    @EventListener
    public void onLoginFailed(AbstractAuthenticationFailureEvent e) {
        try {
            String login = String.valueOf(e.getAuthentication().getPrincipal());
            String shown = login.length() > 60 ? login.substring(0, 60) : login;
            boolean locked = guard != null && guard.failed(login, currentIp());
            audit.log(null, login, Module.AUTH, Action.LOGIN_FAILED, null, "", "",
                    "Невдала спроба входу з логіном «" + shown + "»" + (locked ? " — вхід тимчасово заблоковано (підбір пароля)" : ""),
                    List.of(), currentIp());
            if (locked) log.warn("Підбір пароля: вхід для «{}» з {} тимчасово заблоковано", shown, currentIp());
        } catch (RuntimeException ex) {
            log.warn("Не вдалося записати невдалий вхід: {}", ex.toString());
        }
    }

    private static String currentIp() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes s ? ip(s.getRequest()) : "";
    }
}
