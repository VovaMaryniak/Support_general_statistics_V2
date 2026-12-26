package ua.supportstats.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final AuditInterceptor audit;

    public WebConfig(AuditInterceptor audit) {
        this.audit = audit;
    }

    private ua.supportstats.service.ShortCache cache;

    @org.springframework.beans.factory.annotation.Autowired
    void setCache(ua.supportstats.service.ShortCache cache) {
        this.cache = cache;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(audit).excludePathPatterns("/notes/**", "/webhooks/**", "/login", "/logout", "/css/**", "/js/**");
        // Будь-яке збереження (POST) скидає короткий кеш довідників — фільтри одразу бачать зміни
        if (cache != null) registry.addInterceptor(new org.springframework.web.servlet.HandlerInterceptor() {
            @Override
            public void afterCompletion(jakarta.servlet.http.HttpServletRequest req, jakarta.servlet.http.HttpServletResponse res,
                                        Object handler, Exception ex) {
                if ("POST".equals(req.getMethod())) cache.clear();
            }
        }).excludePathPatterns("/webhooks/**", "/css/**", "/js/**");
    }
}
