package ua.supportstats.service;

import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

/** Завершує активні сесії користувача (після зміни логіна, пароля чи вимкнення доступу). */
@Service
public class UserSessions {
    private final SessionRegistry registry;

    public UserSessions(SessionRegistry registry) {
        this.registry = registry;
    }

    public void expire(String username) {
        for (Object p : registry.getAllPrincipals()) {
            String name = p instanceof UserDetails ud ? ud.getUsername() : String.valueOf(p);
            if (name.equalsIgnoreCase(username)) {
                registry.getAllSessions(p, false).forEach(SessionInformation::expireNow);
            }
        }
    }
}
