package com.hms.pharmacy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hms.common.Roles;
import com.hms.pharmacy.PharmacyService.Alerts;
import com.hms.pharmacy.PharmacyService.Category;
import com.hms.pharmacy.PharmacyService.DispenseResult;
import com.hms.pharmacy.PharmacyService.ItemSummary;
import com.hms.pharmacy.PharmacyService.StockBatch;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/v1/pharmacy")
@Tag(name = "Pharmacy & inventory", description = "Batches, FEFO dispensing, low-stock and expiry alerts")
public class PharmacyController {

    public record ReceiveRequest(@NotBlank String itemName, @NotNull Category category, @NotBlank String batchNo,
                                 @Min(1) int quantity, @NotBlank String unit,
                                 @NotNull @DecimalMin("0.00") BigDecimal unitPrice, LocalDate expiryDate,
                                 @Min(0) int reorderLevel, boolean controlledSubstance) {
    }

    public record DispenseRequest(@NotBlank String itemName, @Min(1) int quantity, Long patientId) {
    }

    private final PharmacyService service;

    PharmacyController(PharmacyService service) {
        this.service = service;
    }

    @GetMapping("/stock")
    @PreAuthorize(Roles.PHARMACY)
    @Operation(summary = "Stock per item, with low-stock flag and nearest expiry")
    public List<ItemSummary> stock() {
        return service.summary();
    }

    @GetMapping("/alerts")
    @PreAuthorize(Roles.PHARMACY)
    public Alerts alerts() {
        return service.alerts();
    }

    @PostMapping("/receive")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.PHARMACY_WRITE)
    @Operation(summary = "Receive a batch into stock")
    public StockBatch receive(@Valid @RequestBody ReceiveRequest r) {
        return service.receive(new StockBatch(r.itemName().trim(), r.category(), r.batchNo(), r.quantity(), r.unit(),
            r.unitPrice(), r.expiryDate(), r.reorderLevel(), r.controlledSubstance()));
    }

    @PostMapping("/dispense")
    @PreAuthorize(Roles.PHARMACY_WRITE)
    @Operation(summary = "Dispense using first-expiry-first-out; expired batches are never used")
    public DispenseResult dispense(@Valid @RequestBody DispenseRequest r) {
        return service.dispense(r.itemName(), r.quantity(), r.patientId());
    }
}
