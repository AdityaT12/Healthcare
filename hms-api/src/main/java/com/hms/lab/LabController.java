package com.hms.lab;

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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

import com.hms.common.Roles;
import com.hms.lab.LabService.LabOrder;
import com.hms.lab.LabService.LabTest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@Transactional // map lazy associations to views inside one transaction
@RequestMapping("/api/v1/lab")
@Tag(name = "Laboratory", description = "LOINC test catalog, orders, results, critical-value acknowledgement")
public class LabController {

    public record TestRequest(@NotBlank String loincCode, @NotBlank String name, @NotBlank String unit,
                              BigDecimal refLow, BigDecimal refHigh, BigDecimal criticalLow, BigDecimal criticalHigh,
                              @NotNull BigDecimal price) {
    }

    public record OrderRequest(@NotNull Long patientId, @NotNull Long testId, boolean urgent) {
    }

    public record ResultRequest(@NotNull BigDecimal value, @Size(max = 500) String comment) {
    }

    public record OrderView(Long id, Long patientId, String patientName, String mrn, String loinc, String test,
                            String unit, String referenceRange, String status, boolean urgent, String specimenBarcode,
                            BigDecimal value, String flag, boolean critical, String comment, Instant orderedAt,
                            Instant resultedAt, Instant criticalAcknowledgedAt) {
        static OrderView from(LabOrder o) {
            LabTest t = o.getTest();
            String range = (t.getRefLow() == null ? "" : t.getRefLow().stripTrailingZeros().toPlainString()) + " - "
                + (t.getRefHigh() == null ? "" : t.getRefHigh().stripTrailingZeros().toPlainString());
            return new OrderView(o.getId(), o.getPatient().getId(), o.getPatient().fullName(), o.getPatient().getMrn(),
                t.getLoincCode(), t.getName(), t.getUnit(), range, o.getStatus().name(), o.isUrgent(),
                o.getSpecimenBarcode(), o.getResultValue(), o.getFlag() == null ? null : o.getFlag().name(),
                o.isCritical(), o.getResultComment(), o.getCreatedAt(), o.getResultedAt(), o.getCriticalAcknowledgedAt());
        }
    }

    private final LabService service;

    LabController(LabService service) {
        this.service = service;
    }

    @GetMapping("/tests")
    @PreAuthorize(Roles.ANY_STAFF)
    public List<LabTest> catalog() {
        return service.catalog();
    }

    @PostMapping("/tests")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.ADMIN)
    public LabTest addTest(@Valid @RequestBody TestRequest r) {
        return service.addTest(new LabTest(r.loincCode(), r.name(), r.unit(), str(r.refLow()), str(r.refHigh()),
            str(r.criticalLow()), str(r.criticalHigh()), r.price().toPlainString()));
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','DOCTOR','NURSE') and @patientAccess.canTreat(#r.patientId())")
    @Operation(summary = "Order a test")
    public OrderView order(@Valid @RequestBody OrderRequest r) {
        return OrderView.from(service.order(r.patientId(), r.testId(), r.urgent()));
    }

    @GetMapping("/worklist")
    @PreAuthorize(Roles.LAB)
    @Operation(summary = "Open orders, urgent first")
    public List<OrderView> worklist() {
        return service.worklist().stream().map(OrderView::from).toList();
    }

    @PostMapping("/orders/{id}/collect")
    @PreAuthorize("hasAnyRole('ADMIN','LAB_TECH','NURSE')")
    @Operation(summary = "Record specimen collection and print a barcode")
    public OrderView collect(@PathVariable Long id) {
        return OrderView.from(service.collect(id));
    }

    @PostMapping("/orders/{id}/result")
    @PreAuthorize(Roles.LAB_WRITE)
    @Operation(summary = "Enter a result; flags N/L/H/LL/HH; critical values alert doctors and nurses")
    public OrderView result(@PathVariable Long id, @Valid @RequestBody ResultRequest r) {
        return OrderView.from(service.result(id, r.value(), r.comment()));
    }

    @PostMapping("/orders/{id}/acknowledge")
    @PreAuthorize(Roles.CLINICAL)
    @Operation(summary = "Acknowledge a critical result (read-back)")
    public OrderView acknowledge(@PathVariable Long id) {
        return OrderView.from(service.acknowledgeCritical(id));
    }

    @GetMapping("/critical/unacknowledged")
    @PreAuthorize(Roles.CLINICAL)
    public List<OrderView> unacknowledged() {
        return service.unacknowledgedCritical().stream().map(OrderView::from).toList();
    }

    @GetMapping("/patients/{patientId}/orders")
    @PreAuthorize("@patientAccess.canRead(#patientId)")
    public List<OrderView> forPatient(@PathVariable Long patientId) {
        return service.forPatient(patientId).stream().map(OrderView::from).toList();
    }

    private static String str(BigDecimal d) {
        return d == null ? null : d.toPlainString();
    }
}
