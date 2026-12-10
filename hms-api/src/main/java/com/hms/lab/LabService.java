package com.hms.lab;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.common.Auditable;
import com.hms.common.CurrentUser;
import com.hms.notification.NotificationService;
import com.hms.patient.Patient;
import com.hms.patient.PatientService;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Laboratory: LOINC-coded test catalog, orders, results with reference-range flags,
 * and critical values that must be acknowledged (escalated when not).
 */
@Service
@Transactional(readOnly = true)
public class LabService {

    /** FHIR Observation.interpretation codes. */
    public enum Flag { N, L, H, LL, HH }

    public enum Status { ORDERED, COLLECTED, RESULTED, CANCELLED }

    @Entity(name = "LabTest")
    @Table(name = "lab_test")
    public static class LabTest {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false, unique = true, length = 20) private String loincCode;
        @Column(nullable = false, length = 120) private String name;
        @Column(nullable = false, length = 30) private String unit;
        @Column(precision = 12, scale = 3) private BigDecimal refLow;
        @Column(precision = 12, scale = 3) private BigDecimal refHigh;
        @Column(precision = 12, scale = 3) private BigDecimal criticalLow;
        @Column(precision = 12, scale = 3) private BigDecimal criticalHigh;
        @Column(nullable = false, precision = 10, scale = 2) private BigDecimal price;
        protected LabTest() { }
        public LabTest(String loinc, String name, String unit, String refLow, String refHigh, String critLow,
                       String critHigh, String price) {
            this.loincCode = loinc; this.name = name; this.unit = unit;
            this.refLow = dec(refLow); this.refHigh = dec(refHigh);
            this.criticalLow = dec(critLow); this.criticalHigh = dec(critHigh); this.price = dec(price);
        }
        private static BigDecimal dec(String s) { return s == null ? null : new BigDecimal(s); }
        public Long getId() { return id; }
        public String getLoincCode() { return loincCode; }
        public String getName() { return name; }
        public String getUnit() { return unit; }
        public BigDecimal getRefLow() { return refLow; }
        public BigDecimal getRefHigh() { return refHigh; }
        public BigDecimal getCriticalLow() { return criticalLow; }
        public BigDecimal getCriticalHigh() { return criticalHigh; }
        public BigDecimal getPrice() { return price; }

        /** Critical limits win over normal limits. */
        public Flag interpret(BigDecimal v) {
            if (criticalLow != null && v.compareTo(criticalLow) <= 0) return Flag.LL;
            if (criticalHigh != null && v.compareTo(criticalHigh) >= 0) return Flag.HH;
            if (refLow != null && v.compareTo(refLow) < 0) return Flag.L;
            if (refHigh != null && v.compareTo(refHigh) > 0) return Flag.H;
            return Flag.N;
        }
    }

    @Entity(name = "LabOrder")
    @Table(name = "lab_order")
    public static class LabOrder extends Auditable {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "patient_id") private Patient patient;
        @ManyToOne(fetch = FetchType.EAGER, optional = false) @JoinColumn(name = "test_id") private LabTest test;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Status status = Status.ORDERED;
        @Column(nullable = false) private boolean urgent;
        @Column(length = 40) private String specimenBarcode;
        private Instant collectedAt;
        @Column(precision = 12, scale = 3) private BigDecimal resultValue;
        @Enumerated(EnumType.STRING) @Column(length = 4) private Flag flag;
        @Column(length = 500) private String resultComment;
        private Instant resultedAt;
        @Column(length = 254) private String resultedBy;
        private Instant criticalAcknowledgedAt;
        @Column(length = 254) private String criticalAcknowledgedBy;
        @Column(nullable = false) private boolean criticalEscalated;
        @Column(nullable = false) private boolean billed;
        protected LabOrder() { }
        public Long getId() { return id; }
        public Patient getPatient() { return patient; }
        public LabTest getTest() { return test; }
        public Status getStatus() { return status; }
        public boolean isUrgent() { return urgent; }
        public String getSpecimenBarcode() { return specimenBarcode; }
        public Instant getCollectedAt() { return collectedAt; }
        public BigDecimal getResultValue() { return resultValue; }
        public Flag getFlag() { return flag; }
        public String getResultComment() { return resultComment; }
        public Instant getResultedAt() { return resultedAt; }
        public String getResultedBy() { return resultedBy; }
        public Instant getCriticalAcknowledgedAt() { return criticalAcknowledgedAt; }
        public String getCriticalAcknowledgedBy() { return criticalAcknowledgedBy; }
        public boolean isBilled() { return billed; }
        public void markBilled() { billed = true; }
        public boolean isCritical() { return flag == Flag.LL || flag == Flag.HH; }
    }

    public interface LabTestRepository extends JpaRepository<LabTest, Long> {
        Optional<LabTest> findByLoincCode(String code);

        List<LabTest> findAllByOrderByNameAsc();
    }

    public interface LabOrderRepository extends JpaRepository<LabOrder, Long> {
        @EntityGraph(attributePaths = {"patient", "test"})
        List<LabOrder> findByStatusInOrderByUrgentDescCreatedAtAsc(List<Status> statuses);

        @EntityGraph(attributePaths = "test")
        List<LabOrder> findByPatientIdOrderByCreatedAtDesc(Long patientId);

        @EntityGraph(attributePaths = {"patient", "test"})
        @Query("""
            select o from LabOrder o
            where o.flag in ('LL', 'HH') and o.criticalAcknowledgedAt is null order by o.resultedAt""")
        List<LabOrder> unacknowledgedCritical();

        @Query("select o from LabOrder o where o.patient.id = :pid and o.status = 'RESULTED' and o.billed = false")
        List<LabOrder> unbilledForPatient(@Param("pid") Long patientId);

        long countByStatusIn(List<Status> statuses);
    }

    private static final Duration ACK_DEADLINE = Duration.ofMinutes(30);

    private final LabTestRepository tests;
    private final LabOrderRepository orders;
    private final PatientService patients;
    private final NotificationService notifications;
    private final AuditService audit;

    LabService(LabTestRepository tests, LabOrderRepository orders, PatientService patients,
               NotificationService notifications, AuditService audit) {
        this.tests = tests;
        this.orders = orders;
        this.patients = patients;
        this.notifications = notifications;
        this.audit = audit;
    }

    public List<LabTest> catalog() {
        return tests.findAllByOrderByNameAsc();
    }

    @Transactional
    public LabTest addTest(LabTest t) {
        if (tests.findByLoincCode(t.getLoincCode()).isPresent()) {
            throw ApiException.conflict("Test with LOINC " + t.getLoincCode() + " exists");
        }
        return tests.save(t);
    }

    @Transactional
    public LabOrder order(Long patientId, Long testId, boolean urgent) {
        LabOrder o = new LabOrder();
        o.patient = patients.load(patientId);
        o.test = tests.findById(testId).orElseThrow(() -> ApiException.notFound("Lab test", testId));
        o.urgent = urgent;
        orders.save(o);
        audit.record("ORDER", "LabOrder", o.getId(), "patient=" + patientId + ", test=" + o.test.getLoincCode());
        return o;
    }

    @Transactional
    public LabOrder collect(Long orderId) {
        LabOrder o = load(orderId);
        if (o.status != Status.ORDERED) {
            throw ApiException.conflict("Specimen already collected");
        }
        o.status = Status.COLLECTED;
        o.collectedAt = Instant.now();
        o.specimenBarcode = String.format("SP%08d", o.getId());
        return o;
    }

    @Transactional
    public LabOrder result(Long orderId, BigDecimal value, String comment) {
        LabOrder o = load(orderId);
        if (o.status != Status.COLLECTED) {
            throw new ApiException(HttpStatus.CONFLICT, "Collect the specimen before entering a result");
        }
        o.resultValue = value;
        o.flag = o.test.interpret(value);
        o.resultComment = comment;
        o.status = Status.RESULTED;
        o.resultedAt = Instant.now();
        o.resultedBy = CurrentUser.username();
        if (o.isCritical()) {
            String msg = "CRITICAL " + o.test.getName() + " = " + value + " " + o.test.getUnit() + " (" + o.flag
                + ") for " + o.patient.fullName() + " " + o.patient.getMrn() + ". Acknowledge within "
                + ACK_DEADLINE.toMinutes() + " minutes.";
            notifications.notifyRole("DOCTOR", "CRITICAL_LAB", o.patient.getId(), msg);
            notifications.notifyRole("NURSE", "CRITICAL_LAB", o.patient.getId(), msg);
        }
        audit.record("RESULT", "LabOrder", orderId, "flag=" + o.flag);
        return o;
    }

    /** Read-back of a critical value by a clinician; recorded for accountability. */
    @Transactional
    public LabOrder acknowledgeCritical(Long orderId) {
        LabOrder o = load(orderId);
        if (!o.isCritical()) {
            throw ApiException.conflict("This result is not critical");
        }
        if (o.criticalAcknowledgedAt == null) {
            o.criticalAcknowledgedAt = Instant.now();
            o.criticalAcknowledgedBy = CurrentUser.username();
            audit.record("CRITICAL_ACK", "LabOrder", orderId, null);
        }
        return o;
    }

    /** Escalates critical results not acknowledged in time. */
    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT2M")
    @Transactional
    public void escalateUnacknowledged() {
        Instant cutoff = Instant.now().minus(ACK_DEADLINE);
        for (LabOrder o : orders.unacknowledgedCritical()) {
            if (!o.criticalEscalated && o.resultedAt.isBefore(cutoff)) {
                o.criticalEscalated = true;
                notifications.notifyRole("ADMIN", "CRITICAL_LAB_ESCALATION", o.patient.getId(),
                    "Unacknowledged critical result for " + o.patient.getMrn() + ": " + o.test.getName());
            }
        }
    }

    public List<LabOrder> worklist() {
        return orders.findByStatusInOrderByUrgentDescCreatedAtAsc(List.of(Status.ORDERED, Status.COLLECTED));
    }

    public List<LabOrder> forPatient(Long patientId) {
        return orders.findByPatientIdOrderByCreatedAtDesc(patientId);
    }

    public List<LabOrder> unacknowledgedCritical() {
        return orders.unacknowledgedCritical();
    }

    public LabOrder load(Long id) {
        return orders.findById(id).orElseThrow(() -> ApiException.notFound("Lab order", id));
    }
}
