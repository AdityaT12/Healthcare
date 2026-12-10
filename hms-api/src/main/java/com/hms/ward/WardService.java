package com.hms.ward;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.common.Auditable;
import com.hms.doctor.Doctor;
import com.hms.doctor.DoctorController.DoctorRepository;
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
import jakarta.persistence.LockModeType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * ADT: Admission, Discharge, Transfer. Beds follow a state machine and every
 * ADT step is kept as an event row (like HL7 v2 A01 admit, A02 transfer, A03 discharge).
 */
@Service
@Transactional(readOnly = true)
public class WardService {

    public enum BedType { GENERAL, SEMI_PRIVATE, PRIVATE, ICU, NICU, ISOLATION }

    public enum BedStatus { AVAILABLE, OCCUPIED, CLEANING, MAINTENANCE }

    @Entity(name = "Bed")
    @Table(name = "bed", uniqueConstraints = @UniqueConstraint(columnNames = {"ward", "bedNumber"}))
    public static class Bed extends Auditable {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false, length = 40) private String ward;
        @Column(nullable = false, length = 10) private String bedNumber;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private BedType type;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private BedStatus status = BedStatus.AVAILABLE;
        @Column(nullable = false, precision = 10, scale = 2) private BigDecimal dailyRate;
        protected Bed() { }
        public Bed(String ward, String bedNumber, BedType type, BigDecimal dailyRate) {
            this.ward = ward; this.bedNumber = bedNumber; this.type = type; this.dailyRate = dailyRate;
        }
        public Long getId() { return id; }
        public String getWard() { return ward; }
        public String getBedNumber() { return bedNumber; }
        public BedType getType() { return type; }
        public BedStatus getStatus() { return status; }
        public BigDecimal getDailyRate() { return dailyRate; }
        void setStatus(BedStatus s) { status = s; }
        public String label() { return ward + "-" + bedNumber; }
    }

    @Entity(name = "Admission")
    @Table(name = "admission")
    public static class Admission extends Auditable {
        public enum Status { ADMITTED, DISCHARGED }
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "patient_id") private Patient patient;
        @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "bed_id") private Bed bed;
        @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "doctor_id") private Doctor attendingDoctor;
        @Column(nullable = false) private Instant admittedAt;
        private Instant dischargedAt;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Status status = Status.ADMITTED;
        @Column(nullable = false, length = 300) private String reason;
        @Column(length = 4000) private String dischargeSummary;
        @Column(nullable = false) private boolean billed;
        protected Admission() { }
        Admission(Patient p, Bed b, Doctor d, String reason, Instant at) {
            patient = p; bed = b; attendingDoctor = d; this.reason = reason; admittedAt = at;
        }
        public Long getId() { return id; }
        public Patient getPatient() { return patient; }
        public Bed getBed() { return bed; }
        public Doctor getAttendingDoctor() { return attendingDoctor; }
        public Instant getAdmittedAt() { return admittedAt; }
        public Instant getDischargedAt() { return dischargedAt; }
        public Status getStatus() { return status; }
        public String getReason() { return reason; }
        public String getDischargeSummary() { return dischargeSummary; }
        public boolean isBilled() { return billed; }
        public void markBilled() { billed = true; }
        /** Billable days: started days, minimum 1. */
        public long lengthOfStayDays(Instant now) {
            Instant end = dischargedAt == null ? now : dischargedAt;
            long hours = Duration.between(admittedAt, end).toHours();
            return Math.max(1, (hours + 23) / 24);
        }
    }

    @Entity(name = "AdtEvent")
    @Table(name = "adt_event")
    public static class AdtEvent {
        public enum Type { ADMIT, TRANSFER, DISCHARGE }
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false) private Long admissionId;
        @Column(nullable = false) private Long patientId;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Type type;
        @Column(length = 60) private String fromBed;
        @Column(length = 60) private String toBed;
        @Column(nullable = false) private Instant at;
        protected AdtEvent() { }
        AdtEvent(Admission a, Type type, String from, String to, Instant at) {
            admissionId = a.getId(); patientId = a.getPatient().getId(); this.type = type; fromBed = from; toBed = to; this.at = at;
        }
        public Long getId() { return id; }
        public Long getAdmissionId() { return admissionId; }
        public Long getPatientId() { return patientId; }
        public Type getType() { return type; }
        public String getFromBed() { return fromBed; }
        public String getToBed() { return toBed; }
        public Instant getAt() { return at; }
    }

    public interface BedRepository extends JpaRepository<Bed, Long> {
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select b from Bed b where b.id = :id")
        Optional<Bed> lockById(@Param("id") Long id);

        List<Bed> findAllByOrderByWardAscBedNumberAsc();

        List<Bed> findByStatusAndTypeOrderByWardAscBedNumberAsc(BedStatus status, BedType type);

        long countByStatus(BedStatus status);
    }

    public interface AdmissionRepository extends JpaRepository<Admission, Long> {
        boolean existsByPatientIdAndStatus(Long patientId, Admission.Status status);

        @EntityGraph(attributePaths = {"patient", "bed", "attendingDoctor"})
        List<Admission> findByStatusOrderByAdmittedAtDesc(Admission.Status status);

        @EntityGraph(attributePaths = {"bed", "attendingDoctor"})
        List<Admission> findByPatientIdOrderByAdmittedAtDesc(Long patientId);

        @EntityGraph(attributePaths = {"patient", "bed"})
        Optional<Admission> findFirstByBedIdAndStatus(Long bedId, Admission.Status status);
    }

    public interface AdtEventRepository extends JpaRepository<AdtEvent, Long> {
        List<AdtEvent> findByAdmissionIdOrderByAtAsc(Long admissionId);
    }

    public record Occupancy(long totalBeds, long occupied, long available, long cleaning, long maintenance,
                            double occupancyPercent, Map<String, Map<String, Long>> byWard) {
    }

    private static final Map<BedStatus, Set<BedStatus>> MANUAL_TRANSITIONS = Map.of(
        BedStatus.CLEANING, Set.of(BedStatus.AVAILABLE, BedStatus.MAINTENANCE),
        BedStatus.AVAILABLE, Set.of(BedStatus.MAINTENANCE),
        BedStatus.MAINTENANCE, Set.of(BedStatus.AVAILABLE),
        BedStatus.OCCUPIED, Set.of());

    private final BedRepository beds;
    private final AdmissionRepository admissions;
    private final AdtEventRepository events;
    private final PatientService patients;
    private final DoctorRepository doctors;
    private final AuditService audit;
    private final Clock clock;

    WardService(BedRepository beds, AdmissionRepository admissions, AdtEventRepository events,
                PatientService patients, DoctorRepository doctors, AuditService audit, Clock clock) {
        this.beds = beds;
        this.admissions = admissions;
        this.events = events;
        this.patients = patients;
        this.doctors = doctors;
        this.audit = audit;
        this.clock = clock;
    }

    public List<Bed> bedBoard() {
        return beds.findAllByOrderByWardAscBedNumberAsc();
    }

    public List<Bed> availableBeds(BedType type) {
        return beds.findByStatusAndTypeOrderByWardAscBedNumberAsc(BedStatus.AVAILABLE, type);
    }

    public Occupancy occupancy() {
        List<Bed> all = beds.findAll();
        Map<String, Map<String, Long>> byWard = new TreeMap<>();
        long occ = 0, avail = 0, clean = 0, maint = 0;
        for (Bed b : all) {
            byWard.computeIfAbsent(b.getWard(), w -> new TreeMap<>()).merge(b.getStatus().name(), 1L, Long::sum);
            switch (b.getStatus()) {
                case OCCUPIED -> occ++;
                case AVAILABLE -> avail++;
                case CLEANING -> clean++;
                case MAINTENANCE -> maint++;
            }
        }
        double pct = all.isEmpty() ? 0 : Math.round(occ * 1000.0 / all.size()) / 10.0;
        return new Occupancy(all.size(), occ, avail, clean, maint, pct, byWard);
    }

    @Transactional
    public Admission admit(Long patientId, Long bedId, Long doctorId, String reason) {
        Patient p = patients.load(patientId);
        if (admissions.existsByPatientIdAndStatus(patientId, Admission.Status.ADMITTED)) {
            throw ApiException.conflict("The patient is already admitted");
        }
        Bed bed = beds.lockById(bedId).orElseThrow(() -> ApiException.notFound("Bed", bedId));
        if (bed.getStatus() != BedStatus.AVAILABLE) {
            throw ApiException.conflict("Bed " + bed.label() + " is " + bed.getStatus());
        }
        Doctor d = doctors.findById(doctorId).orElseThrow(() -> ApiException.notFound("Doctor", doctorId));
        bed.setStatus(BedStatus.OCCUPIED);
        Instant now = clock.instant();
        Admission a = admissions.save(new Admission(p, bed, d, reason, now));
        events.save(new AdtEvent(a, AdtEvent.Type.ADMIT, null, bed.label(), now));
        audit.record("ADMIT", "Patient", patientId, "bed=" + bed.label());
        return a;
    }

    @Transactional
    public Admission transfer(Long admissionId, Long newBedId) {
        Admission a = active(admissionId);
        Bed target = beds.lockById(newBedId).orElseThrow(() -> ApiException.notFound("Bed", newBedId));
        if (target.getStatus() != BedStatus.AVAILABLE) {
            throw ApiException.conflict("Bed " + target.label() + " is " + target.getStatus());
        }
        Bed old = a.bed;
        old.setStatus(BedStatus.CLEANING);
        target.setStatus(BedStatus.OCCUPIED);
        a.bed = target;
        events.save(new AdtEvent(a, AdtEvent.Type.TRANSFER, old.label(), target.label(), clock.instant()));
        audit.record("TRANSFER", "Patient", a.getPatient().getId(), old.label() + " -> " + target.label());
        return a;
    }

    @Transactional
    public Admission discharge(Long admissionId, String summary) {
        Admission a = active(admissionId);
        Instant now = clock.instant();
        a.status = Admission.Status.DISCHARGED;
        a.dischargedAt = now;
        a.dischargeSummary = summary;
        a.bed.setStatus(BedStatus.CLEANING); // housekeeping must release the bed
        events.save(new AdtEvent(a, AdtEvent.Type.DISCHARGE, a.bed.label(), null, now));
        audit.record("DISCHARGE", "Patient", a.getPatient().getId(), "stay days=" + a.lengthOfStayDays(now));
        return a;
    }

    @Transactional
    public Bed setBedStatus(Long bedId, BedStatus next) {
        Bed b = beds.lockById(bedId).orElseThrow(() -> ApiException.notFound("Bed", bedId));
        if (!MANUAL_TRANSITIONS.get(b.getStatus()).contains(next)) {
            throw ApiException.conflict("Cannot change bed from " + b.getStatus() + " to " + next);
        }
        b.setStatus(next);
        return b;
    }

    @Transactional
    public Bed addBed(String ward, String number, BedType type, BigDecimal rate) {
        return beds.save(new Bed(ward, number, type, rate));
    }

    public List<Admission> currentInpatients() {
        return admissions.findByStatusOrderByAdmittedAtDesc(Admission.Status.ADMITTED);
    }

    public List<Admission> history(Long patientId) {
        return admissions.findByPatientIdOrderByAdmittedAtDesc(patientId);
    }

    public List<AdtEvent> events(Long admissionId) {
        return events.findByAdmissionIdOrderByAtAsc(admissionId);
    }

    public Admission load(Long id) {
        return admissions.findById(id).orElseThrow(() -> ApiException.notFound("Admission", id));
    }

    private Admission active(Long id) {
        Admission a = load(id);
        if (a.getStatus() != Admission.Status.ADMITTED) {
            throw ApiException.conflict("Admission is already discharged");
        }
        return a;
    }
}
