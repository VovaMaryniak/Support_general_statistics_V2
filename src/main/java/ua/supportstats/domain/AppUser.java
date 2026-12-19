package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

@Entity
@Table(name = "app_users")
public class AppUser {
    public enum Role {
        ADMIN("Керівник відділу технічної підтримки"), USER("Менеджер технічної підтримки");

        private final String label;

        Role(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String username;

    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName = "";

    @Column(name = "password_hash", nullable = false, length = 200)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Role role = Role.USER;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    protected AppUser() {
    }

    public AppUser(String username, String fullName, String passwordHash, Role role) {
        this.username = username;
        this.fullName = fullName == null ? "" : fullName;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    /** Примітка до імені керівника в записах, які він вносить: «Оксана(керівник відділу технічної підтримки)». */
    public static final String HEAD_NOTE = "(керівник відділу технічної підтримки)";

    /** Підпис автора запису: для керівника відділу — з приміткою про посаду. */
    public String getSignature() {
        return role == Role.USER ? getDisplayName() : headSignature(getDisplayName());
    }

    /** Ім'я керівника з приміткою (для записів, де автор збережений лише текстом). */
    public static String headSignature(String name) {
        if (name == null || name.isBlank() || name.endsWith(HEAD_NOTE)) return name;
        return name.strip() + HEAD_NOTE;
    }

    public String getDisplayName() {
        return fullName.isBlank() ? username : fullName;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getFullName() { return fullName; }
    public void setUsername(String v) { username = v; }
    public void setFullName(String v) { fullName = v == null ? "" : v; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String v) { passwordHash = v; }
    public Role getRole() { return role; }
    public void setRole(Role v) { role = v; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { enabled = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Instant v) { lastLoginAt = v; }
}
