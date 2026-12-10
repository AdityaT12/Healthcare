package com.hms.clinical;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hms.audit.AuditService;
import com.hms.clinical.MedicationSafety.Severity;
import com.hms.clinical.MedicationSafety.Warning;
import com.hms.clinical.News2.Consciousness;
import com.hms.common.ApiException;
import com.hms.common.Auditable;
import com.hms.common.CurrentUser;
import com.hms.doctor.Doctor;
import com.hms.doctor.DoctorController.DoctorRepository;
import com.hms.notification.NotificationService;
import com.hms.patient.Patient;
import com.hms.patient.PatientService;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

@Service
@Transactional(readOnly = true)
public class ClinicalService {

    // ------------------------------------------------------------------ vitals + NEWS2

    @Entity(name = "VitalSigns")
    @Table(name = "vital_signs")
    public static class VitalSigns {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false) private Long patientId;
        @Column(nullable = false) private Instant recordedAt;
        @Column(nullable = false, length = 254) private String recordedBy;
        private int respirationRate;
        private int spo2;
        private boolean onOxygen;
        private boolean scale2;
        private int systolicBp;
        private int diastolicBp;
        private int pulse;
        @Enumerated(EnumType.STRING) @Column(length = 20) private Consciousness consciousness;
        private double temperatureC;
        private int news2Score;
        @Enumerated(EnumType.STRING) @Column(length = 20) private News2.Risk news2Risk;
        protected VitalSigns() { }
        public Long getId() { return id; }
        public Long getPatientId() { return patientId; }
        public Instant getRecordedAt() { return recordedAt; }
        public String getRecordedBy() { return recordedBy; }
        public int getRespirationRate() { return respirationRate; }
        public int getSpo2() { return spo2; }
        public boolean isOnOxygen() { return onOxygen; }
        public boolean isScale2() { return scale2; }
        public int getSystolicBp() { return systolicBp; }
        public int getDiastolicBp() { return diastolicBp; }
        public int getPulse() { return pulse; }
        public Consciousness getConsciousness() { return consciousness; }
        public double getTemperatureC() { return temperatureC; }
        public int getNews2Score() { return news2Score; }
        public News2.Risk getNews2Risk() { return news2Risk; }
    }

    public interface VitalsRepository extends JpaRepository<VitalSigns, Long> {
        List<VitalSigns> findTop50ByPatientIdOrderByRecordedAtDesc(Long patientId);

        @Query("select v from VitalSigns v where v.recordedAt > :since and v.news2Score >= 5 order by v.news2Score desc")
        List<VitalSigns> highRiskSince(@Param("since") Instant since);
    }

    public record VitalsInput(int respirationRate, int spo2, boolean onOxygen, boolean useScale2, int systolicBp,
                              int diastolicBp, int pulse, Consciousness consciousness, double temperatureC) {
    }

    public record VitalsResult(VitalSigns vitals, News2.Result news2) {
    }

    // ------------------------------------------------------------------ prescriptions

    @Embeddable
    public static class PrescriptionItem {
        @Column(nullable = false, length = 100) private String drug;
        /** RxNorm concept id when known, for interoperability. */
        @Column(length = 20) private String rxNormCode;
        @Column(nullable = false, length = 40) private String dose;
        @Column(nullable = false, length = 30) private String route;
        @Column(nullable = false, length = 40) private String frequency;
        private int durationDays;
        @Column(length = 200) private String instructions;
        protected PrescriptionItem() { }
        public PrescriptionItem(String drug, String rxNormCode, String dose, String route, String frequency,
                                int durationDays, String instructions) {
            this.drug = drug; this.rxNormCode = rxNormCode; this.dose = dose; this.route = route;
            this.frequency = frequency; this.durationDays = durationDays; this.instructions = instructions;
        }
        public String getDrug() { return drug; }
        public String getRxNormCode() { return rxNormCode; }
        public String getDose() { return dose; }
        public String getRoute() { return route; }
        public String getFrequency() { return frequency; }
        public int getDurationDays() { return durationDays; }
        public String getInstructions() { return instructions; }
    }

    @Entity(name = "Prescription")
    @Table(name = "prescription")
    public static class Prescription extends Auditable {
        public enum Status { ACTIVE, COMPLETED, CANCELLED }
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "patient_id") private Patient patient;
        @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "doctor_id") private Doctor doctor;
        @ElementCollection(fetch = FetchType.EAGER)
        @CollectionTable(name = "prescription_item", joinColumns = @JoinColumn(name = "prescription_id"))
        @OrderColumn(name = "line_no")
        private List<PrescriptionItem> items = new ArrayList<>();
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Status status = Status.ACTIVE;
        @Column(length = 1000) private String diagnosis;
        /** Warnings shown at prescribing time, kept for the record. */
        @Column(length = 2000) private String safetyWarnings;
        @Column(length = 500) private String overrideReason;
        protected Prescription() { }
        public Long getId() { return id; }
        public Patient getPatient() { return patient; }
        public Doctor getDoctor() { return doctor; }
        public List<PrescriptionItem> getItems() { return items; }
        public Status getStatus() { return status; }
        public String getDiagnosis() { return diagnosis; }
        public String getSafetyWarnings() { return safetyWarnings; }
        public String getOverrideReason() { return overrideReason; }
    }

    public interface PrescriptionRepository extends JpaRepository<Prescription, Long> {
        @EntityGraph(attributePaths = "doctor")
        List<Prescription> findByPatientIdOrderByCreatedAtDesc(Long patientId);

        List<Prescription> findByPatientIdAndStatus(Long patientId, Prescription.Status status);
    }

    public record PrescriptionResult(Prescription prescription, List<Warning> warnings) {
    }

    /** Thrown when high-severity warnings exist and no override reason was given. */
    public static class SafetyBlockedException extends ApiException {
        private final List<Warning> warnings;

        SafetyBlockedException(List<Warning> warnings) {
            super(HttpStatus.UNPROCESSABLE_CONTENT,
                "Safety check found high-severity warnings. Review them and send overrideReason to continue.");
            this.warnings = warnings;
        }

        public List<Warning> getWarnings() {
            return warnings;
        }
    }

    private final VitalsRepository vitals;
    private final PrescriptionRepository prescriptions;
    private final PatientService patients;
    private final DoctorRepository doctors;
    private final MedicationSafety safety;
    private final NotificationService notifications;
    private final AuditService audit;

    ClinicalService(VitalsRepository vitals, PrescriptionRepository prescriptions, PatientService patients,
                    DoctorRepository doctors, MedicationSafety safety, NotificationService notifications,
                    AuditService audit) {
        this.vitals = vitals;
        this.prescriptions = prescriptions;
        this.patients = patients;
        this.doctors = doctors;
        this.safety = safety;
        this.notifications = notifications;
        this.audit = audit;
    }

    @Transactional
    public VitalsResult recordVitals(Long patientId, VitalsInput in) {
        Patient p = patients.load(patientId);
        News2.Result result = News2.score(new News2.Input(in.respirationRate(), in.spo2(), in.onOxygen(),
            in.useScale2(), in.systolicBp(), in.pulse(),
            in.consciousness() == null ? Consciousness.ALERT : in.consciousness(), in.temperatureC()));
        VitalSigns v = new VitalSigns();
        v.patientId = patientId;
        v.recordedAt = Instant.now();
        v.recordedBy = CurrentUser.username();
        v.respirationRate = in.respirationRate();
        v.spo2 = in.spo2();
        v.onOxygen = in.onOxygen();
        v.scale2 = in.useScale2();
        v.systolicBp = in.systolicBp();
        v.diastolicBp = in.diastolicBp();
        v.pulse = in.pulse();
        v.consciousness = in.consciousness() == null ? Consciousness.ALERT : in.consciousness();
        v.temperatureC = in.temperatureC();
        v.news2Score = result.score();
        v.news2Risk = result.risk();
        vitals.save(v);
        if (result.risk() != News2.Risk.LOW) {
            String msg = "NEWS2 " + result.score() + " (" + result.risk() + ") for " + p.fullName() + " " + p.getMrn()
                + ". " + result.response();
            notifications.notifyRole("NURSE", "NEWS2_ALERT", patientId, msg);
            if (result.risk() == News2.Risk.HIGH || result.risk() == News2.Risk.MEDIUM) {
                notifications.notifyRole("DOCTOR", "NEWS2_ALERT", patientId, msg);
            }
        }
        audit.record("CREATE", "VitalSigns", v.getId(), "patient=" + patientId + ", NEWS2=" + result.score());
        return new VitalsResult(v, result);
    }

    public List<VitalSigns> vitalsHistory(Long patientId) {
        return vitals.findTop50ByPatientIdOrderByRecordedAtDesc(patientId);
    }

    public List<VitalSigns> highRiskLast24h() {
        return vitals.highRiskSince(Instant.now().minusSeconds(86_400));
    }

    /** Pre-check without saving (for a "check" button in the UI). */
    public List<Warning> checkMedications(Long patientId, List<String> drugs) {
        Patient p = patients.load(patientId);
        return safety.check(drugs, p.getAllergies(), currentDrugs(patientId));
    }

    @Transactional
    public PrescriptionResult prescribe(Long patientId, Long doctorId, String diagnosis, List<PrescriptionItem> items,
                                        String overrideReason) {
        Patient p = patients.load(patientId);
        Doctor d = doctors.findById(doctorId).orElseThrow(() -> ApiException.notFound("Doctor", doctorId));
        List<Warning> warnings = safety.check(items.stream().map(PrescriptionItem::getDrug).toList(),
            p.getAllergies(), currentDrugs(patientId));
        boolean high = warnings.stream().anyMatch(w -> w.severity() == Severity.HIGH);
        if (high && (overrideReason == null || overrideReason.isBlank())) {
            audit.record("RX_BLOCKED", "Patient", patientId, warnings.size() + " warning(s)");
            throw new SafetyBlockedException(warnings);
        }
        Prescription rx = new Prescription();
        rx.patient = p;
        rx.doctor = d;
        rx.items.addAll(items);
        rx.diagnosis = diagnosis;
        rx.safetyWarnings = warnings.isEmpty() ? null : String.join(" | ", warnings.stream().map(Warning::message).toList());
        rx.overrideReason = high ? overrideReason : null;
        prescriptions.save(rx);
        audit.record(high ? "RX_OVERRIDE" : "CREATE", "Prescription", rx.getId(),
            high ? "override: " + overrideReason : "patient=" + patientId);
        return new PrescriptionResult(rx, warnings);
    }

    @Transactional
    public Prescription setPrescriptionStatus(Long id, Prescription.Status status) {
        Prescription rx = prescriptions.findById(id).orElseThrow(() -> ApiException.notFound("Prescription", id));
        if (rx.status != Prescription.Status.ACTIVE) {
            throw ApiException.conflict("Prescription is already " + rx.status);
        }
        rx.status = status;
        audit.record("STATUS_" + status, "Prescription", id, null);
        return rx;
    }

    public List<Prescription> prescriptionsFor(Long patientId) {
        return prescriptions.findByPatientIdOrderByCreatedAtDesc(patientId);
    }

    public Prescription loadPrescription(Long id) {
        return prescriptions.findById(id).orElseThrow(() -> ApiException.notFound("Prescription", id));
    }

    private List<String> currentDrugs(Long patientId) {
        return prescriptions.findByPatientIdAndStatus(patientId, Prescription.Status.ACTIVE).stream()
            .flatMap(rx -> rx.getItems().stream()).map(PrescriptionItem::getDrug).toList();
    }
}
