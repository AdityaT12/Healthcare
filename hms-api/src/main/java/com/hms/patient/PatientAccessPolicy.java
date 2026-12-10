package com.hms.patient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.common.CurrentUser;
import com.hms.common.Roles;
import com.hms.notification.NotificationService;
import com.hms.security.StaffRepository;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Object-level authorization for patient data (OWASP API1: Broken Object Level Authorization).
 * A role is not enough: a doctor sees a chart only when on the patient's care team
 * (an appointment or an admission as attending doctor), or through time-boxed break-the-glass access.
 * Use in controllers: {@code @PreAuthorize("@patientAccess.canRead(#patientId)")}.
 */
@Component("patientAccess")
public class PatientAccessPolicy {

    public enum ReasonCode { EMERGENCY_TREATMENT, CONSULT_REQUEST, CONTINUITY_OF_CARE, OTHER }

    /** A time-boxed emergency grant. HIPAA requires an emergency access procedure. */
    @Entity(name = "BreakGlassGrant")
    @Table(name = "break_glass_grant")
    public static class BreakGlassGrant {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(nullable = false) private Long staffId;
        @Column(nullable = false, length = 254) private String staffEmail;
        @Column(nullable = false) private Long patientId;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30) private ReasonCode reasonCode;
        @Column(nullable = false, length = 500) private String justification;
        @Column(nullable = false) private Instant grantedAt;
        @Column(nullable = false) private Instant expiresAt;
        private Instant reviewedAt;
        @Column(length = 254) private String reviewedBy;
        @Column(length = 500) private String reviewNote;

        protected BreakGlassGrant() {
        }

        BreakGlassGrant(Long staffId, String staffEmail, Long patientId, ReasonCode code, String justification,
                        Duration duration) {
            this.staffId = staffId;
            this.staffEmail = staffEmail;
            this.patientId = patientId;
            this.reasonCode = code;
            this.justification = justification;
            this.grantedAt = Instant.now();
            this.expiresAt = grantedAt.plus(duration);
        }

        public Long getId() { return id; }
        public Long getStaffId() { return staffId; }
        public String getStaffEmail() { return staffEmail; }
        public Long getPatientId() { return patientId; }
        public ReasonCode getReasonCode() { return reasonCode; }
        public String getJustification() { return justification; }
        public Instant getGrantedAt() { return grantedAt; }
        public Instant getExpiresAt() { return expiresAt; }
        public Instant getReviewedAt() { return reviewedAt; }
        public String getReviewedBy() { return reviewedBy; }
        public String getReviewNote() { return reviewNote; }
    }

    public interface BreakGlassRepository extends JpaRepository<BreakGlassGrant, Long> {
        boolean existsByStaffIdAndPatientIdAndExpiresAtAfter(Long staffId, Long patientId, Instant now);

        List<BreakGlassGrant> findByReviewedAtIsNullOrderByGrantedAtDesc();
    }

    private static final Duration GRANT_TIME = Duration.ofMinutes(60);

    private final EntityManager em;
    private final BreakGlassRepository grants;

    PatientAccessPolicy(EntityManager em, BreakGlassRepository grants) {
        this.em = em;
        this.grants = grants;
    }

    /** True when the signed-in staff member may open this patient's record. */
    @Transactional(readOnly = true)
    public boolean canRead(Long patientId) {
        if (patientId == null) {
            return false;
        }
        if (CurrentUser.hasRole("ADMIN")) {
            return true;
        }
        Long staffId = CurrentUser.id();
        if (grants.existsByStaffIdAndPatientIdAndExpiresAtAfter(staffId, patientId, Instant.now())) {
            return true;
        }
        Boolean restricted = em.createQuery("select p.restricted from Patient p where p.id = :id", Boolean.class)
            .setParameter("id", patientId).getResultList().stream().findFirst().orElse(null);
        if (restricted == null) {
            return true; // unknown id: let the service return a clean 404
        }
        if (restricted) {
            return false;
        }
        if (CurrentUser.hasRole("DOCTOR")) {
            return isOnCareTeam(staffId, patientId);
        }
        // Nurses, front desk, lab, pharmacy and billing need the record for their task.
        return CurrentUser.hasRole("NURSE") || CurrentUser.hasRole("RECEPTIONIST") || CurrentUser.hasRole("LAB_TECH")
            || CurrentUser.hasRole("PHARMACIST") || CurrentUser.hasRole("BILLING");
    }

    /** Clinical write access: care team (or break-the-glass) and a clinical role. */
    @Transactional(readOnly = true)
    public boolean canTreat(Long patientId) {
        return (CurrentUser.hasRole("ADMIN") || CurrentUser.hasRole("DOCTOR") || CurrentUser.hasRole("NURSE"))
            && canRead(patientId);
    }

    private boolean isOnCareTeam(Long staffId, Long patientId) {
        Long appointments = em.createQuery("""
                select count(a) from Appointment a
                where a.patient.id = :pid and a.doctor.staffUserId = :sid""", Long.class)
            .setParameter("pid", patientId).setParameter("sid", staffId).getSingleResult();
        if (appointments > 0) {
            return true;
        }
        Long admissions = em.createQuery("""
                select count(a) from Admission a
                where a.patient.id = :pid and a.attendingDoctor.staffUserId = :sid""", Long.class)
            .setParameter("pid", patientId).setParameter("sid", staffId).getSingleResult();
        return admissions > 0;
    }

    // ---------------------------------------------------------------- break-the-glass API

    public record EmergencyAccessRequest(@NotNull ReasonCode reasonCode,
                                         @NotBlank @Size(min = 10, max = 500) String justification,
                                         @NotBlank String currentPassword) {
    }

    public record ReviewRequest(@NotBlank @Size(max = 500) String note) {
    }

    @RestController
    @RequestMapping("/api/v1")
    @Tag(name = "Break-the-glass", description = "Emergency access to a chart, time-boxed and reviewed")
    static class BreakGlassController {

        private final BreakGlassRepository grants;
        private final PatientService patients;
        private final StaffRepository staff;
        private final PasswordEncoder encoder;
        private final AuditService audit;
        private final NotificationService notifications;

        BreakGlassController(BreakGlassRepository grants, PatientService patients, StaffRepository staff,
                             PasswordEncoder encoder, AuditService audit, NotificationService notifications) {
            this.grants = grants;
            this.patients = patients;
            this.staff = staff;
            this.encoder = encoder;
            this.audit = audit;
            this.notifications = notifications;
        }

        @PostMapping("/patients/{patientId}/emergency-access")
        @ResponseStatus(HttpStatus.CREATED)
        @PreAuthorize(Roles.CLINICAL)
        @Transactional
        @Operation(summary = "Break the glass: 60-minute access with a reason and password re-entry (step-up)")
        public BreakGlassGrant request(@PathVariable Long patientId, @Valid @RequestBody EmergencyAccessRequest req) {
            var me = staff.findById(CurrentUser.id()).orElseThrow(() -> ApiException.notFound("Staff", CurrentUser.id()));
            if (!encoder.matches(req.currentPassword(), me.getPasswordHash())) {
                audit.record("BREAK_GLASS_DENIED", "Patient", patientId, "step-up failed");
                throw new ApiException(HttpStatus.FORBIDDEN, "Password check failed");
            }
            patients.load(patientId);
            BreakGlassGrant grant = grants.save(new BreakGlassGrant(me.getId(), me.getEmail(), patientId,
                req.reasonCode(), req.justification(), GRANT_TIME));
            audit.record("BREAK_GLASS", "Patient", patientId, req.reasonCode() + ": " + req.justification());
            notifications.notifyRole("ADMIN", "BREAK_GLASS", patientId,
                me.getFullName() + " used emergency access (" + req.reasonCode() + "). Review required.");
            return grant;
        }

        @GetMapping("/break-glass/pending-review")
        @PreAuthorize(Roles.ADMIN)
        @Operation(summary = "Emergency accesses that the privacy officer has not reviewed")
        public List<BreakGlassGrant> pending() {
            return grants.findByReviewedAtIsNullOrderByGrantedAtDesc();
        }

        @PostMapping("/break-glass/{id}/review")
        @PreAuthorize(Roles.ADMIN)
        @Transactional
        @Operation(summary = "Record the retrospective review of an emergency access")
        public BreakGlassGrant review(@PathVariable Long id, @Valid @RequestBody ReviewRequest req) {
            BreakGlassGrant g = grants.findById(id).orElseThrow(() -> ApiException.notFound("Grant", id));
            g.reviewedAt = Instant.now();
            g.reviewedBy = CurrentUser.username();
            g.reviewNote = req.note();
            audit.record("BREAK_GLASS_REVIEWED", "Patient", g.getPatientId(), req.note());
            return g;
        }
    }
}
