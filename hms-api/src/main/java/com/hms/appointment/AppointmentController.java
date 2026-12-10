package com.hms.appointment;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

import com.hms.appointment.Appointment.Mode;
import com.hms.appointment.Appointment.Status;
import com.hms.appointment.AppointmentService.AvailableSlot;
import com.hms.appointment.AppointmentService.NoShowRisk;
import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@Transactional // map lazy associations to views inside one transaction
@RequestMapping("/api/v1/appointments")
@Tag(name = "Appointments", description = "Slot booking with conflict checks, check-in, video visits, reminders")
public class AppointmentController {

    public record BookRequest(@NotNull Long patientId, @NotNull Long doctorId, @NotNull @Future LocalDateTime start,
                              Mode mode, @Size(max = 300) String reason) {
    }

    public record RescheduleRequest(@NotNull @Future LocalDateTime start) {
    }

    public record StatusRequest(@NotNull Status status, @Size(max = 300) String cancelReason) {
    }

    public record AppointmentResponse(Long id, Long patientId, String patientName, String mrn, Long doctorId,
                                      String doctorName, String department, LocalDateTime start, LocalDateTime end,
                                      String status, String mode, String reason, String cancelReason,
                                      int noShowRisk, String videoLinkPath) {
        static AppointmentResponse from(Appointment a) {
            return new AppointmentResponse(a.getId(), a.getPatient().getId(), a.getPatient().fullName(),
                a.getPatient().getMrn(), a.getDoctor().getId(), a.getDoctor().getFullName(),
                a.getDoctor().getDepartment(), a.getStartTime(), a.getEndTime(), a.getStatus().name(),
                a.getMode().name(), a.getReason(), a.getCancelReason(), a.getNoShowRisk(),
                a.getTelemedicineToken() == null ? null
                    : "/api/v1/appointments/" + a.getId() + "/video?token=" + a.getTelemedicineToken());
        }
    }

    private final AppointmentService service;

    AppointmentController(AppointmentService service) {
        this.service = service;
    }

    @GetMapping("/availability")
    @PreAuthorize(Roles.ANY_STAFF)
    @Operation(summary = "Free slots for a doctor on a date")
    public List<AvailableSlot> availability(@RequestParam Long doctorId,
                                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.availability(doctorId, date);
    }

    @GetMapping
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Day schedule, optionally for one doctor or one status")
    public List<AppointmentResponse> schedule(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long doctorId, @RequestParam(required = false) Status status) {
        return service.schedule(date == null ? LocalDate.now() : date, doctorId, status).stream()
            .map(AppointmentResponse::from).toList();
    }

    @GetMapping("/patient/{patientId}")
    @PreAuthorize("@patientAccess.canRead(#patientId)")
    @Operation(summary = "A patient's appointment history")
    public List<AppointmentResponse> forPatient(@PathVariable Long patientId) {
        return service.forPatient(patientId).stream().map(AppointmentResponse::from).toList();
    }

    @PostMapping
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Book a slot. Rejects double-booking of the doctor or the patient (409).")
    public ResponseEntity<AppointmentResponse> book(@Valid @RequestBody BookRequest req) {
        Appointment a = service.book(req.patientId(), req.doctorId(), req.start(), req.mode(), req.reason());
        return ResponseEntity.created(URI.create("/api/v1/appointments/" + a.getId()))
            .body(AppointmentResponse.from(a));
    }

    @PostMapping("/{id}/reschedule")
    @PreAuthorize(Roles.FRONT_DESK)
    public AppointmentResponse reschedule(@PathVariable Long id, @Valid @RequestBody RescheduleRequest req) {
        return AppointmentResponse.from(service.reschedule(id, req.start()));
    }

    @PostMapping("/{id}/status")
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Check in, start, complete, cancel or mark no-show (state machine)")
    public AppointmentResponse changeStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return AppointmentResponse.from(service.changeStatus(id, req.status(), req.cancelReason()));
    }

    @GetMapping("/no-show-risk")
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Explainable no-show risk for a planned visit")
    public NoShowRisk noShowRisk(@RequestParam Long patientId, @RequestParam LocalDateTime start) {
        return service.noShowRisk(patientId, start);
    }

    @GetMapping("/{id}/video")
    @PreAuthorize(Roles.ANY_STAFF)
    @Operation(summary = "Join a video visit (link valid only in the visit window)")
    public java.util.Map<String, String> video(@PathVariable Long id, @RequestParam String token) {
        return java.util.Map.of("roomUrl", service.joinVideoVisit(id, token));
    }
}
