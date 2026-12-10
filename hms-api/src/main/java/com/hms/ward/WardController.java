package com.hms.ward;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

import com.hms.common.Roles;
import com.hms.ward.WardService.Admission;
import com.hms.ward.WardService.AdtEvent;
import com.hms.ward.WardService.Bed;
import com.hms.ward.WardService.BedStatus;
import com.hms.ward.WardService.BedType;
import com.hms.ward.WardService.Occupancy;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@Transactional // map lazy associations to views inside one transaction
@RequestMapping("/api/v1/wards")
@Tag(name = "Wards & beds (ADT)", description = "Bed board, admit, transfer, discharge")
public class WardController {

    public record AdmitRequest(@NotNull Long patientId, @NotNull Long bedId, @NotNull Long doctorId,
                               @NotBlank @Size(max = 300) String reason) {
    }

    public record TransferRequest(@NotNull Long newBedId) {
    }

    public record DischargeRequest(@NotBlank @Size(max = 4000) String dischargeSummary) {
    }

    public record BedRequest(@NotBlank String ward, @NotBlank String bedNumber, @NotNull BedType type,
                             @NotNull @DecimalMin("0.00") BigDecimal dailyRate) {
    }

    public record BedView(Long id, String ward, String bedNumber, String type, String status, BigDecimal dailyRate) {
        static BedView from(Bed b) {
            return new BedView(b.getId(), b.getWard(), b.getBedNumber(), b.getType().name(), b.getStatus().name(),
                b.getDailyRate());
        }
    }

    public record AdmissionView(Long id, Long patientId, String patientName, String mrn, String bed, String doctor,
                                Instant admittedAt, Instant dischargedAt, String status, String reason,
                                long lengthOfStayDays, String dischargeSummary) {
        static AdmissionView from(Admission a) {
            return new AdmissionView(a.getId(), a.getPatient().getId(), a.getPatient().fullName(),
                a.getPatient().getMrn(), a.getBed().label(), a.getAttendingDoctor().getFullName(), a.getAdmittedAt(),
                a.getDischargedAt(), a.getStatus().name(), a.getReason(), a.lengthOfStayDays(Instant.now()),
                a.getDischargeSummary());
        }
    }

    private final WardService service;

    WardController(WardService service) {
        this.service = service;
    }

    @GetMapping("/beds")
    @PreAuthorize(Roles.WARD)
    @Operation(summary = "Bed board: every bed and its status")
    public List<BedView> beds(@RequestParam(required = false) BedType availableOfType) {
        List<Bed> list = availableOfType == null ? service.bedBoard() : service.availableBeds(availableOfType);
        return list.stream().map(BedView::from).toList();
    }

    @GetMapping("/occupancy")
    @PreAuthorize(Roles.ANY_STAFF)
    @Operation(summary = "Occupancy totals and per-ward breakdown")
    public Occupancy occupancy() {
        return service.occupancy();
    }

    @PostMapping("/beds")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.ADMIN)
    public BedView addBed(@Valid @RequestBody BedRequest req) {
        return BedView.from(service.addBed(req.ward(), req.bedNumber(), req.type(), req.dailyRate()));
    }

    @PostMapping("/beds/{id}/status")
    @PreAuthorize(Roles.WARD)
    @Operation(summary = "Housekeeping: CLEANING -> AVAILABLE, or take a bed in/out of MAINTENANCE")
    public BedView bedStatus(@PathVariable Long id, @RequestParam BedStatus status) {
        return BedView.from(service.setBedStatus(id, status));
    }

    @GetMapping("/inpatients")
    @PreAuthorize(Roles.WARD)
    @Operation(summary = "Current inpatient census")
    public List<AdmissionView> inpatients() {
        return service.currentInpatients().stream().map(AdmissionView::from).toList();
    }

    @PostMapping("/admissions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.WARD)
    @Operation(summary = "Admit a patient to an available bed")
    public AdmissionView admit(@Valid @RequestBody AdmitRequest req) {
        return AdmissionView.from(service.admit(req.patientId(), req.bedId(), req.doctorId(), req.reason()));
    }

    @PostMapping("/admissions/{id}/transfer")
    @PreAuthorize(Roles.WARD)
    public AdmissionView transfer(@PathVariable Long id, @Valid @RequestBody TransferRequest req) {
        return AdmissionView.from(service.transfer(id, req.newBedId()));
    }

    @PostMapping("/admissions/{id}/discharge")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR')")
    @Operation(summary = "Discharge with a summary; the bed goes to CLEANING")
    public AdmissionView discharge(@PathVariable Long id, @Valid @RequestBody DischargeRequest req) {
        return AdmissionView.from(service.discharge(id, req.dischargeSummary()));
    }

    @GetMapping("/admissions/{id}/events")
    @PreAuthorize(Roles.WARD)
    @Operation(summary = "ADT event history of one admission")
    public List<AdtEvent> events(@PathVariable Long id) {
        return service.events(id);
    }

    @GetMapping("/admissions/patient/{patientId}")
    @PreAuthorize("@patientAccess.canRead(#patientId)")
    public List<AdmissionView> history(@PathVariable Long patientId) {
        return service.history(patientId).stream().map(AdmissionView::from).toList();
    }
}
