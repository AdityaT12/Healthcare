package com.hms.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import com.hms.common.ApiException;
import com.hms.common.Auditable;
import com.hms.config.AppProperties;
import com.hms.lab.LabService.LabOrder;
import com.hms.lab.LabService.LabOrderRepository;
import com.hms.patient.Patient;
import com.hms.patient.PatientService;
import com.hms.ward.WardService;
import com.hms.ward.WardService.Admission;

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

/**
 * Billing: invoices with line items, tax, discount and an insurance / patient split, plus payments.
 * All money is BigDecimal with HALF_UP rounding to 2 places.
 */
@Service
@Transactional(readOnly = true)
public class BillingService {

    public enum ChargeCategory { CONSULTATION, ROOM, LAB, PHARMACY, PROCEDURE, BLOOD, AMBULANCE, OTHER }

    public enum InvoiceStatus { ISSUED, PARTIALLY_PAID, PAID, VOID }

    public enum PaymentMethod { CASH, CARD, UPI, BANK_TRANSFER, INSURANCE }

    @Embeddable
    public static class LineItem {
        @Column(nullable = false, length = 200) private String description;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private ChargeCategory category;
        @Column(nullable = false) private int quantity;
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal unitPrice;
        /** Insurance covers this line (coverage percent applies). */
        @Column(nullable = false) private boolean insurable;
        protected LineItem() { }
        public LineItem(String description, ChargeCategory category, int quantity, BigDecimal unitPrice, boolean insurable) {
            this.description = description; this.category = category; this.quantity = quantity;
            this.unitPrice = unitPrice; this.insurable = insurable;
        }
        public String getDescription() { return description; }
        public ChargeCategory getCategory() { return category; }
        public int getQuantity() { return quantity; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public boolean isInsurable() { return insurable; }
        public BigDecimal getAmount() { return money(unitPrice.multiply(BigDecimal.valueOf(quantity))); }
    }

    @Embeddable
    public static class Payment {
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal amount;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PaymentMethod method;
        @Column(length = 60) private String reference;
        @Column(nullable = false) private Instant paidAt;
        protected Payment() { }
        Payment(BigDecimal amount, PaymentMethod method, String reference) {
            this.amount = amount; this.method = method; this.reference = reference; this.paidAt = Instant.now();
        }
        public BigDecimal getAmount() { return amount; }
        public PaymentMethod getMethod() { return method; }
        public String getReference() { return reference; }
        public Instant getPaidAt() { return paidAt; }
    }

    @Entity(name = "Invoice")
    @Table(name = "invoice")
    public static class Invoice extends Auditable {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(unique = true, length = 20) private String invoiceNumber;
        @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "patient_id") private Patient patient;
        @ElementCollection(fetch = FetchType.EAGER)
        @CollectionTable(name = "invoice_line", joinColumns = @JoinColumn(name = "invoice_id"))
        @OrderColumn(name = "line_no")
        private List<LineItem> lines = new ArrayList<>();
        @ElementCollection
        @CollectionTable(name = "invoice_payment", joinColumns = @JoinColumn(name = "invoice_id"))
        @OrderColumn(name = "payment_no")
        private List<Payment> payments = new ArrayList<>();
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal subtotal = BigDecimal.ZERO;
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal discount = BigDecimal.ZERO;
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal tax = BigDecimal.ZERO;
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal total = BigDecimal.ZERO;
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal insurancePays = BigDecimal.ZERO;
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal patientPays = BigDecimal.ZERO;
        @Column(nullable = false, precision = 12, scale = 2) private BigDecimal amountPaid = BigDecimal.ZERO;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private InvoiceStatus status = InvoiceStatus.ISSUED;
        @Column(length = 3) private String currency;
        @Column(length = 300) private String voidReason;
        protected Invoice() { }
        public Long getId() { return id; }
        public String getInvoiceNumber() { return invoiceNumber; }
        public Patient getPatient() { return patient; }
        public List<LineItem> getLines() { return lines; }
        public List<Payment> getPayments() { return payments; }
        public BigDecimal getSubtotal() { return subtotal; }
        public BigDecimal getDiscount() { return discount; }
        public BigDecimal getTax() { return tax; }
        public BigDecimal getTotal() { return total; }
        public BigDecimal getInsurancePays() { return insurancePays; }
        public BigDecimal getPatientPays() { return patientPays; }
        public BigDecimal getAmountPaid() { return amountPaid; }
        public BigDecimal getBalanceDue() { return money(total.subtract(amountPaid)); }
        public InvoiceStatus getStatus() { return status; }
        public String getCurrency() { return currency; }
        public String getVoidReason() { return voidReason; }
    }

    public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
        @EntityGraph(attributePaths = "patient")
        List<Invoice> findByPatientIdOrderByCreatedAtDesc(Long patientId);

        @EntityGraph(attributePaths = "patient")
        List<Invoice> findByStatusInOrderByCreatedAtAsc(List<InvoiceStatus> statuses);

        @Query("select coalesce(sum(i.total), 0) from Invoice i where i.status <> 'VOID' and i.createdAt >= :from")
        BigDecimal billedSince(@Param("from") Instant from);
    }

    /** Result of the price calculation; a pure function, easy to unit-test. */
    public record Totals(BigDecimal subtotal, BigDecimal discount, BigDecimal tax, BigDecimal total,
                         BigDecimal insurancePays, BigDecimal patientPays) {
    }

    /**
     * Tax is charged on (subtotal - discount). Insurance pays coverage x the insurable share of the
     * taxed total; the patient pays the rest.
     */
    public static Totals calculate(List<LineItem> lines, BigDecimal discount, BigDecimal taxRate,
                                   BigDecimal coverage) {
        BigDecimal subtotal = money(lines.stream().map(LineItem::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal disc = money(discount == null ? BigDecimal.ZERO : discount.min(subtotal));
        BigDecimal net = subtotal.subtract(disc);
        BigDecimal tax = money(net.multiply(taxRate));
        BigDecimal total = money(net.add(tax));
        BigDecimal insurable = lines.stream().filter(LineItem::isInsurable).map(LineItem::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal insurance = BigDecimal.ZERO;
        if (coverage != null && subtotal.signum() > 0) {
            BigDecimal insurableShare = insurable.divide(subtotal, 10, RoundingMode.HALF_UP);
            insurance = money(total.multiply(insurableShare).multiply(coverage));
        }
        return new Totals(subtotal, disc, tax, total, insurance, money(total.subtract(insurance)));
    }

    static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private final InvoiceRepository invoices;
    private final PatientService patients;
    private final WardService wards;
    private final LabOrderRepository labOrders;
    private final AppProperties props;
    private final AuditService audit;

    BillingService(InvoiceRepository invoices, PatientService patients, WardService wards,
                   LabOrderRepository labOrders, AppProperties props, AuditService audit) {
        this.invoices = invoices;
        this.patients = patients;
        this.wards = wards;
        this.labOrders = labOrders;
        this.props = props;
        this.audit = audit;
    }

    @Transactional
    public Invoice create(Long patientId, List<LineItem> lines, BigDecimal discount) {
        if (lines.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "An invoice needs at least one line");
        }
        Patient p = patients.load(patientId);
        Invoice inv = new Invoice();
        inv.patient = p;
        inv.lines.addAll(lines);
        inv.currency = props.billing().currency();
        Totals t = calculate(lines, discount, props.billing().taxRate(), p.getInsuranceCoverage());
        inv.subtotal = t.subtotal();
        inv.discount = t.discount();
        inv.tax = t.tax();
        inv.total = t.total();
        inv.insurancePays = t.insurancePays();
        inv.patientPays = t.patientPays();
        invoices.saveAndFlush(inv);
        inv.invoiceNumber = String.format("INV-%d-%06d", LocalDate.now().getYear(), inv.getId());
        audit.record("CREATE", "Invoice", inv.getId(), inv.invoiceNumber + " total=" + inv.total);
        return inv;
    }

    /** Builds an invoice from an admission: room days, attending doctor visits, and unbilled lab results. */
    @Transactional
    public Invoice fromAdmission(Long admissionId) {
        Admission a = wards.load(admissionId);
        if (a.isBilled()) {
            throw ApiException.conflict("This admission is already billed");
        }
        long days = a.lengthOfStayDays(Instant.now());
        List<LineItem> lines = new ArrayList<>();
        lines.add(new LineItem("Room " + a.getBed().label() + " (" + a.getBed().getType() + ")", ChargeCategory.ROOM,
            (int) days, a.getBed().getDailyRate(), true));
        lines.add(new LineItem("Daily visit, " + a.getAttendingDoctor().getFullName(), ChargeCategory.CONSULTATION,
            (int) days, a.getAttendingDoctor().getConsultationFee(), true));
        for (LabOrder o : labOrders.unbilledForPatient(a.getPatient().getId())) {
            lines.add(new LineItem("Lab: " + o.getTest().getName(), ChargeCategory.LAB, 1, o.getTest().getPrice(), true));
            o.markBilled();
        }
        a.markBilled();
        return create(a.getPatient().getId(), lines, BigDecimal.ZERO);
    }

    @Transactional
    public Invoice pay(Long invoiceId, BigDecimal amount, PaymentMethod method, String reference) {
        Invoice inv = load(invoiceId);
        if (inv.status == InvoiceStatus.VOID || inv.status == InvoiceStatus.PAID) {
            throw ApiException.conflict("Invoice is " + inv.status);
        }
        BigDecimal amt = money(amount);
        if (amt.signum() <= 0 || amt.compareTo(inv.getBalanceDue()) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Amount must be between 0.01 and " + inv.getBalanceDue());
        }
        inv.payments.add(new Payment(amt, method, reference));
        inv.amountPaid = money(inv.amountPaid.add(amt));
        inv.status = inv.getBalanceDue().signum() == 0 ? InvoiceStatus.PAID : InvoiceStatus.PARTIALLY_PAID;
        audit.record("PAYMENT", "Invoice", invoiceId, method + " " + amt);
        return inv;
    }

    @Transactional
    public Invoice voidInvoice(Long invoiceId, String reason) {
        Invoice inv = load(invoiceId);
        if (inv.amountPaid.signum() > 0) {
            throw ApiException.conflict("Refund payments before voiding");
        }
        inv.status = InvoiceStatus.VOID;
        inv.voidReason = reason;
        audit.record("VOID", "Invoice", invoiceId, reason);
        return inv;
    }

    public Invoice load(Long id) {
        return invoices.findById(id).orElseThrow(() -> ApiException.notFound("Invoice", id));
    }

    public List<Invoice> forPatient(Long patientId) {
        return invoices.findByPatientIdOrderByCreatedAtDesc(patientId);
    }

    public List<Invoice> outstanding() {
        return invoices.findByStatusInOrderByCreatedAtAsc(List.of(InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID));
    }

    public BigDecimal billedToday() {
        return invoices.billedSince(LocalDate.now().atStartOfDay().toInstant(ZoneOffset.UTC));
    }
}
