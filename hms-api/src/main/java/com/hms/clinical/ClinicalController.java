package com.hms.clinical;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

import com.hms.clinical.ClinicalService.Prescription;
import com.hms.clinical.ClinicalService.PrescriptionItem;
import com.hms.clinical.ClinicalService.SafetyBlockedException;
import com.hms.clinical.ClinicalService.VitalSigns;
import com.hms.clinical.ClinicalService.VitalsInput;
import com.hms.clinical.ClinicalService.VitalsResult;
import com.hms.clinical.MedicationSafety.Warning;
import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@Transactional // map lazy associations to views inside one transaction
@RequestMapping("/api/v1/clinical")
@Tag(name = "Clinical", description = "Vital signs with NEWS2 early warning, and safe prescribing")
public class ClinicalController {

    public record VitalsRequest(@Min(0) @Max(80) int respirationRate, @Min(50) @Max(100) int spo2, boolean onOxygen,
                                boolean useScale2, @Min(30) @Max(300) int systolicBp, @Min(20) @Max(200) int diastolicBp,
                                @Min(20) @Max(250) int pulse, News2.Consciousness consciousness,
                                @Min(25) @Max(45) double temperatureC) {
    }

    public record ItemRequest(@NotBlank @Size(max = 100) String drug, @Size(max = 20) String rxNormCode,
                              @NotBlank String dose, @NotBlank String route, @NotBlank String frequency,
                              @Min(1) @Max(365) int durationDays, @Size(max = 200) String instructions) {
    }

    public record PrescribeRequest(@NotNull Long doctorId, @Size(max = 1000) String diagnosis,
                                   @NotEmpty List<@Valid ItemRequest> items, @Size(max = 500) String overrideReason) {
    }

    public record CheckRequest(@NotEmpty List<@NotBlank String> drugs) {
    }

    public record PrescriptionView(Long id, Long patientId, String doctor, String status, String diagnosis,
                                   List<PrescriptionItem> items, String safetyWarnings, String overrideReason,
                                   Instant createdAt, String createdBy) {
        static PrescriptionView from(Prescription p) {
            return new PrescriptionView(p.getId(), p.getPatient().getId(), p.getDoctor().getFullName(),
                p.getStatus().name(), p.getDiagnosis(), p.getItems(), p.getSafetyWarnings(), p.getOverrideReason(),
                p.getCreatedAt(), p.getCreatedBy());
        }
    }

    public record PrescribeResponse(PrescriptionView prescription, List<Warning> warnings) {
    }

    private final ClinicalService service;

    ClinicalController(ClinicalService service) {
        this.service = service;
    }

    @PostMapping("/patients/{patientId}/vitals")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@patientAccess.canTreat(#patientId)")
    @Operation(summary = "Record vitals; returns the NEWS2 score with its breakdown and alerts staff when raised")
    public VitalsResult recordVitals(@PathVariable Long patientId, @Valid @RequestBody VitalsRequest r) {
        return service.recordVitals(patientId, new VitalsInput(r.respirationRate(), r.spo2(), r.onOxygen(),
            r.useScale2(), r.systolicBp(), r.diastolicBp(), r.pulse(), r.consciousness(), r.temperatureC()));
    }

    @GetMapping("/patients/{patientId}/vitals")
    @PreAuthorize("@patientAccess.canRead(#patientId)")
    public List<VitalSigns> vitals(@PathVariable Long patientId) {
        return service.vitalsHistory(patientId);
    }

    @GetMapping("/news2/high-risk")
    @PreAuthorize(Roles.CLINICAL)
    @Operation(summary = "Vitals with NEWS2 >= 5 in the last 24 hours (deteriorating patients)")
    public List<VitalSigns> highRisk() {
        return service.highRiskLast24h();
    }

    @PostMapping("/patients/{patientId}/medication-check")
    @PreAuthorize("@patientAccess.canTreat(#patientId)")
    @Operation(summary = "Check drugs for allergy and interaction problems without saving")
    public List<Warning> check(@PathVariable Long patientId, @Valid @RequestBody CheckRequest req) {
        return service.checkMedications(patientId, req.drugs());
    }

    @PostMapping("/patients/{patientId}/prescriptions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR') and @patientAccess.canTreat(#patientId)")
    @Operation(summary = "Prescribe. High-severity warnings block (422) unless overrideReason is given; overrides are audited.")
    public PrescribeResponse prescribe(@PathVariable Long patientId, @Valid @RequestBody PrescribeRequest req) {
        var items = req.items().stream().map(i -> new PrescriptionItem(i.drug().trim(), i.rxNormCode(), i.dose(),
            i.route(), i.frequency(), i.durationDays(), i.instructions())).toList();
        var result = service.prescribe(patientId, req.doctorId(), req.diagnosis(), items, req.overrideReason());
        return new PrescribeResponse(PrescriptionView.from(result.prescription()), result.warnings());
    }

    @GetMapping("/patients/{patientId}/prescriptions")
    @PreAuthorize("@patientAccess.canRead(#patientId)")
    public List<PrescriptionView> prescriptions(@PathVariable Long patientId) {
        return service.prescriptionsFor(patientId).stream().map(PrescriptionView::from).toList();
    }

    @PostMapping("/prescriptions/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','PHARMACIST')")
    @Operation(summary = "Complete or cancel an active prescription")
    public PrescriptionView status(@PathVariable Long id, @RequestParam Prescription.Status status) {
        return PrescriptionView.from(service.setPrescriptionStatus(id, status));
    }

    /** Returns the warnings inside the problem detail, so the UI can show them. */
    @ExceptionHandler(SafetyBlockedException.class)
    ProblemDetail blocked(SafetyBlockedException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        pd.setTitle("Medication safety check");
        pd.setProperty("warnings", ex.getWarnings());
        return pd;
    }
}
