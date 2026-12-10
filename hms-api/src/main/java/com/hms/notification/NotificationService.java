package com.hms.notification;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.hms.common.ApiException;
import com.hms.common.CurrentUser;
import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * Staff alerts (critical labs, NEWS2, low stock, break-the-glass) and patient reminders.
 * Patient messages go to an outbox table; a real SMS/email gateway would read it.
 */
@Service
public class NotificationService {

    @Entity(name = "Notification")
    @Table(name = "notification", indexes = @Index(name = "idx_notification_role", columnList = "audienceRole,readAt"))
    public static class Notification {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        /** Staff role that should see it, or PATIENT for an outbound message. */
        @Column(nullable = false, length = 20) private String audienceRole;
        @Column(nullable = false, length = 30) private String type;
        private Long patientId;
        @Column(nullable = false, length = 500) private String message;
        @Column(nullable = false) private Instant createdAt = Instant.now();
        private Instant readAt;
        @Column(length = 254) private String readBy;

        protected Notification() {
        }

        Notification(String audienceRole, String type, Long patientId, String message) {
            this.audienceRole = audienceRole;
            this.type = type;
            this.patientId = patientId;
            this.message = message.length() > 500 ? message.substring(0, 500) : message;
        }

        public Long getId() { return id; }
        public String getAudienceRole() { return audienceRole; }
        public String getType() { return type; }
        public Long getPatientId() { return patientId; }
        public String getMessage() { return message; }
        public Instant getCreatedAt() { return createdAt; }
        public Instant getReadAt() { return readAt; }
        public String getReadBy() { return readBy; }
    }

    public interface NotificationRepository extends JpaRepository<Notification, Long> {
        @Query("select n from Notification n where n.audienceRole in :roles order by n.createdAt desc")
        List<Notification> forRoles(@Param("roles") List<String> roles, PageRequest page);

        @Query("select n from Notification n where n.audienceRole in :roles and n.readAt is null order by n.createdAt desc")
        List<Notification> unreadForRoles(@Param("roles") List<String> roles, PageRequest page);

        long countByAudienceRoleAndReadAtIsNull(String role);

        boolean existsByTypeAndPatientIdAndMessage(String type, Long patientId, String message);
    }

    private final NotificationRepository repo;

    NotificationService(NotificationRepository repo) {
        this.repo = repo;
    }

    @Transactional
    public void notifyRole(String role, String type, Long patientId, String message) {
        repo.save(new Notification(role, type, patientId, message));
    }

    /** Adds the notification only if the same one does not exist yet (scheduled jobs run repeatedly). */
    @Transactional
    public void notifyOnce(String role, String type, Long patientId, String message) {
        if (!repo.existsByTypeAndPatientIdAndMessage(type, patientId, message)) {
            notifyRole(role, type, patientId, message);
        }
    }

    public long unreadFor(String role) {
        return repo.countByAudienceRoleAndReadAtIsNull(role);
    }

    @RestController
    @RequestMapping("/api/v1/notifications")
    @Tag(name = "Notifications", description = "Alerts for the signed-in staff member's role")
    static class NotificationController {

        private final NotificationRepository repo;

        NotificationController(NotificationRepository repo) {
            this.repo = repo;
        }

        @GetMapping
        @PreAuthorize(Roles.ANY_STAFF)
        @Operation(summary = "My role's alerts, newest first")
        List<Notification> mine(@RequestParam(defaultValue = "true") boolean unreadOnly) {
            return unreadOnly ? repo.unreadForRoles(myRoles(), PageRequest.of(0, 100))
                : repo.forRoles(myRoles(), PageRequest.of(0, 100));
        }

        @GetMapping("/outbox")
        @PreAuthorize(Roles.FRONT_DESK)
        @Operation(summary = "Patient reminders waiting for the SMS/email gateway")
        List<Notification> outbox() {
            return repo.unreadForRoles(List.of("PATIENT"), PageRequest.of(0, 100));
        }

        @PostMapping("/{id}/read")
        @PreAuthorize(Roles.ANY_STAFF)
        @Transactional
        @Operation(summary = "Mark an alert as read (acknowledged)")
        Notification markRead(@PathVariable Long id) {
            Notification n = repo.findById(id).orElseThrow(() -> ApiException.notFound("Notification", id));
            if (!myRoles().contains(n.audienceRole)) {
                throw ApiException.forbidden("This alert is for another role");
            }
            n.readAt = Instant.now();
            n.readBy = CurrentUser.username();
            return n;
        }

        private static List<String> myRoles() {
            return CurrentUser.jwt().map(j -> j.getClaimAsStringList("roles")).orElse(List.of());
        }
    }
}
