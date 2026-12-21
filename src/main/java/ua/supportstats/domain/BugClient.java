package ua.supportstats.domain;

import java.time.Instant;

import jakarta.persistence.*;

/** Клієнт, який звертався з багом, і чи повідомили його про виправлення. */
@Entity
@Table(name = "bug_clients")
public class BugClient {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bug_id")
    private Bug bug;

    /** Звернення (дзвінок, чат, заявка), з якого клієнта додано, — якщо є. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interaction_id")
    private Interaction interaction;

    @Column(name = "customer_org", nullable = false, length = 300)
    private String customerOrg = "";
    @Column(name = "customer_name", nullable = false, length = 200)
    private String customerName = "";
    @Column(name = "customer_position", nullable = false, length = 200)
    private String customerPosition = "";
    @Column(nullable = false, length = 40)
    private String phone = "";
    /** E-mail, Telegram, Viber тощо — куди повідомити. */
    @Column(nullable = false, length = 300)
    private String contact = "";
    /** Яким каналом клієнт звертався. */
    @Column(nullable = false, length = 60)
    private String channel = "";
    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt = Instant.now();
    @Column(nullable = false, length = 1000)
    private String note = "";

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "added_by_id")
    private AppUser addedByUser;
    @Column(name = "added_by", nullable = false, length = 200)
    private String addedBy = "";
    @Column(name = "added_at", nullable = false)
    private Instant addedAt = Instant.now();

    @Column(nullable = false)
    private boolean notified;
    @Column(name = "notified_at")
    private Instant notifiedAt;
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "notified_by_id")
    private AppUser notifiedByUser;
    @Column(name = "notified_by", nullable = false, length = 200)
    private String notifiedBy = "";
    /** Як повідомили: телефоном, у Telegram, листом… */
    @Column(name = "notified_via", nullable = false, length = 60)
    private String notifiedVia = "";

    protected BugClient() {
    }

    public BugClient(Bug bug, AppUser addedBy) {
        this.bug = bug;
        this.addedByUser = addedBy;
        this.addedBy = addedBy == null ? "" : addedBy.getDisplayName();
    }

    public void setDetails(String org, String name, String position, String phone, String contact, String channel,
                           Instant reportedAt, String note) {
        this.customerOrg = org;
        this.customerName = name;
        this.customerPosition = position;
        this.phone = phone;
        this.contact = contact;
        this.channel = channel;
        if (reportedAt != null) this.reportedAt = reportedAt;
        this.note = note;
    }

    public void markNotified(AppUser by, String via) {
        notified = true;
        notifiedAt = Instant.now();
        notifiedByUser = by;
        notifiedBy = by == null ? "" : by.getDisplayName();
        notifiedVia = via == null ? "" : via;
    }

    public void unmarkNotified() {
        notified = false;
        notifiedAt = null;
        notifiedByUser = null;
        notifiedBy = "";
        notifiedVia = "";
    }

    /** Як звертатися в повідомленні: ПІБ, або заклад. */
    public String getGreetingName() {
        return !customerName.isBlank() ? customerName : customerOrg;
    }

    public String getAddedByLabel() { return addedByUser != null ? addedByUser.getSignature() : addedBy; }
    public String getNotifiedByLabel() { return notifiedByUser != null ? notifiedByUser.getSignature() : notifiedBy; }
    public boolean isAddedBy(AppUser u) { return u != null && addedByUser != null && addedByUser.getId().equals(u.getId()); }

    public Long getId() { return id; }
    public Bug getBug() { return bug; }
    public Interaction getInteraction() { return interaction; }
    public void setInteraction(Interaction i) { this.interaction = i; }
    public String getCustomerOrg() { return customerOrg; }
    public String getCustomerName() { return customerName; }
    public String getCustomerPosition() { return customerPosition; }
    public String getPhone() { return phone; }
    public String getContact() { return contact; }
    public String getChannel() { return channel; }
    public Instant getReportedAt() { return reportedAt; }
    public String getNote() { return note; }
    public Instant getAddedAt() { return addedAt; }
    public boolean isNotified() { return notified; }
    public Instant getNotifiedAt() { return notifiedAt; }
    public String getNotifiedVia() { return notifiedVia; }
    public void setNotifiedAt(Instant at) { this.notifiedAt = at; }
}
