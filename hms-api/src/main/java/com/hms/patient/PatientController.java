package com.hms.patient;

import java.net.URI;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hms.common.PageResponse;
import com.hms.common.Roles;
import com.hms.patient.PatientService.PatientRequest;
import com.hms.patient.PatientService.PatientResponse;
import com.hms.patient.PatientService.PatientSummary;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/patients")
@Tag(name = "Patients", description = "Registration, search and demographics. Every read is audit-logged.")
public class PatientController {

    private final PatientService service;

    PatientController(PatientService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(Roles.PATIENT_READ)
    @Operation(summary = "Search by name, MRN or phone (paged)")
    public PageResponse<PatientSummary> search(@RequestParam(required = false) String q,
            @PageableDefault(size = 20, sort = "lastName", direction = Sort.Direction.ASC) Pageable pageable) {
        return PageResponse.of(service.search(q, pageable), p -> p);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@patientAccess.canRead(#id)")
    @Operation(summary = "Full patient record. Doctors need a care-team link or break-the-glass access.")
    public PatientResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Register a patient. Gives a medical record number (MRN). Warns on duplicates.")
    public ResponseEntity<PatientResponse> create(@Valid @RequestBody PatientRequest req,
                                                  @RequestParam(defaultValue = "false") boolean allowDuplicate) {
        PatientResponse created = service.create(req, allowDuplicate);
        return ResponseEntity.created(URI.create("/api/v1/patients/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','NURSE','RECEPTIONIST') and @patientAccess.canRead(#id)")
    @Operation(summary = "Update demographics, allergies, insurance and consent")
    public PatientResponse update(@PathVariable Long id, @Valid @RequestBody PatientRequest req) {
        return service.update(id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(Roles.ADMIN)
    @Operation(summary = "Deactivate a record (records are kept, not deleted)")
    public void deactivate(@PathVariable Long id) {
        service.deactivate(id);
    }
}
