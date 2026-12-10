package com.hms.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hms.billing.BillingService.ChargeCategory;
import com.hms.billing.BillingService.Invoice;
import com.hms.billing.BillingService.LineItem;
import com.hms.billing.BillingService.Payment;
import com.hms.billing.BillingService.PaymentMethod;
import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

@RestController
@Transactional
@RequestMapping("/api/v1/billing")
@Tag(name = "Billing", description = "Invoices, insurance split, payments")
public class BillingController {

    public record LineRequest(@NotBlank String description, @NotNull ChargeCategory category, @Min(1) int quantity,
                              @NotNull @DecimalMin("0.00") BigDecimal unitPrice, boolean insurable) {
    }

    public record InvoiceRequest(@NotNull Long patientId, @NotEmpty List<@Valid LineRequest> lines,
                                 @DecimalMin("0.00") BigDecimal discount) {
    }

    public record PaymentRequest(@NotNull @DecimalMin("0.01") BigDecimal amount, @NotNull PaymentMethod method,
                                 String reference) {
    }

    public record InvoiceView(Long id, String invoiceNumber, Long patientId, String patientName, String mrn,
                              String insuranceProvider, List<LineItem> lines, BigDecimal subtotal, BigDecimal discount,
                              BigDecimal tax, BigDecimal total, BigDecimal insurancePays, BigDecimal patientPays,
                              BigDecimal amountPaid, BigDecimal balanceDue, String status, String currency,
                              List<Payment> payments, Instant createdAt) {
        static InvoiceView from(Invoice i) {
            return new InvoiceView(i.getId(), i.getInvoiceNumber(), i.getPatient().getId(), i.getPatient().fullName(),
                i.getPatient().getMrn(), i.getPatient().getInsuranceProvider(), i.getLines(), i.getSubtotal(),
                i.getDiscount(), i.getTax(), i.getTotal(), i.getInsurancePays(), i.getPatientPays(), i.getAmountPaid(),
                i.getBalanceDue(), i.getStatus().name(), i.getCurrency(), List.copyOf(i.getPayments()), i.getCreatedAt());
        }
    }

    private final BillingService service;

    BillingController(BillingService service) {
        this.service = service;
    }

    @PostMapping("/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.BILLING)
    @Operation(summary = "Create an invoice; tax and insurance split are calculated")
    public InvoiceView create(@Valid @RequestBody InvoiceRequest r) {
        var lines = r.lines().stream().map(l -> new LineItem(l.description(), l.category(), l.quantity(),
            l.unitPrice(), l.insurable())).toList();
        return InvoiceView.from(service.create(r.patientId(), lines, r.discount()));
    }

    @PostMapping("/invoices/from-admission/{admissionId}")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.BILLING)
    @Operation(summary = "Bill an admission: room days, doctor visits and unbilled lab tests")
    public InvoiceView fromAdmission(@PathVariable Long admissionId) {
        return InvoiceView.from(service.fromAdmission(admissionId));
    }

    @GetMapping("/invoices/{id}")
    @PreAuthorize(Roles.BILLING)
    public InvoiceView get(@PathVariable Long id) {
        return InvoiceView.from(service.load(id));
    }

    @GetMapping("/invoices/outstanding")
    @PreAuthorize(Roles.BILLING)
    @Operation(summary = "Accounts receivable: unpaid and partly paid invoices")
    public List<InvoiceView> outstanding() {
        return service.outstanding().stream().map(InvoiceView::from).toList();
    }

    @GetMapping("/patients/{patientId}/invoices")
    @PreAuthorize("hasAnyRole('ADMIN','BILLING','RECEPTIONIST') and @patientAccess.canRead(#patientId)")
    public List<InvoiceView> forPatient(@PathVariable Long patientId) {
        return service.forPatient(patientId).stream().map(InvoiceView::from).toList();
    }

    @PostMapping("/invoices/{id}/payments")
    @PreAuthorize(Roles.BILLING)
    @Operation(summary = "Record a payment; status becomes PARTIALLY_PAID or PAID")
    public InvoiceView pay(@PathVariable Long id, @Valid @RequestBody PaymentRequest r) {
        return InvoiceView.from(service.pay(id, r.amount(), r.method(), r.reference()));
    }

    @PostMapping("/invoices/{id}/void")
    @PreAuthorize("hasAnyRole('ADMIN','BILLING')")
    public InvoiceView voidInvoice(@PathVariable Long id, @RequestBody java.util.Map<String, String> body) {
        return InvoiceView.from(service.voidInvoice(id, body.getOrDefault("reason", "")));
    }
}
