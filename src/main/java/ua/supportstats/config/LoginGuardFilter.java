package ua.supportstats.config;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

import ua.supportstats.service.LoginGuard;
import ua.supportstats.web.AuditInterceptor;

/** Не перевіряємо пароль взагалі, поки для логіна чи IP діє блокування після підбору. */
public class LoginGuardFilter extends OncePerRequestFilter {
    private final LoginGuard guard;

    public LoginGuardFilter(LoginGuard guard) {
        this.guard = guard;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !("POST".equals(req.getMethod()) && (req.getContextPath() + "/login").equals(req.getRequestURI()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        long minutes = guard.lockedMinutes(req.getParameter("username"), AuditInterceptor.ip(req));
        if (minutes > 0) {
            res.sendRedirect(req.getContextPath() + "/login?locked=" + minutes);
            return;
        }
        chain.doFilter(req, res);
    }
}
