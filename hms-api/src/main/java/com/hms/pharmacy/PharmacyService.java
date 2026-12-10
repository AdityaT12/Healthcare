package com.hms.pharmacy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.common.Auditable;
import com.hms.notification.NotificationService;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Pharmacy and store inventory by batch. Dispensing uses FEFO (first-expiry-first-out)
 * and never takes from expired batches. Replaces the legacy inventory module.
 */
@Service
@Transactional(readOnly = true)
public class PharmacyService {

    public enum Category { MEDICINE, CONSUMABLE, EQUIPMENT }

    @Entity(name = "StockBatch")
    @Table(name = "stock_batch", uniqueConstraints = @UniqueConstraint(columnNames = {"itemName", "batchNo"}))
    public static class StockBatch extends Auditable {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false, length = 100) private String itemName;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Category category;
        @Column(nullable = false, length = 40) private String batchNo;
        @Column(nullable = false) private int quantity;
        @Column(nullable = false, length = 20) private String unit;
        @Column(nullable = false, precision = 10, scale = 2) private BigDecimal unitPrice;
        private LocalDate expiryDate;
        /** Reorder point for the whole item (all batches). */
        @Column(nullable = false) private int reorderLevel;
        @Column(nullable = false) private boolean controlledSubstance;
        protected StockBatch() { }
        public StockBatch(String itemName, Category category, String batchNo, int quantity, String unit,
                          BigDecimal unitPrice, LocalDate expiryDate, int reorderLevel, boolean controlled) {
            this.itemName = itemName; this.category = category; this.batchNo = batchNo; this.quantity = quantity;
            this.unit = unit; this.unitPrice = unitPrice; this.expiryDate = expiryDate;
            this.reorderLevel = reorderLevel; this.controlledSubstance = controlled;
        }
        public Long getId() { return id; }
        public String getItemName() { return itemName; }
        public Category getCategory() { return category; }
        public String getBatchNo() { return batchNo; }
        public int getQuantity() { return quantity; }
        public String getUnit() { return unit; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public LocalDate getExpiryDate() { return expiryDate; }
        public int getReorderLevel() { return reorderLevel; }
        public boolean isControlledSubstance() { return controlledSubstance; }
    }

    public interface StockRepository extends JpaRepository<StockBatch, Long> {
        @Query("""
            select b from StockBatch b
            where lower(b.itemName) = lower(:name) and b.quantity > 0
              and (b.expiryDate is null or b.expiryDate >= :today)
            order by b.expiryDate asc nulls last""")
        List<StockBatch> usableBatchesFefo(@Param("name") String name, @Param("today") LocalDate today);

        List<StockBatch> findAllByOrderByItemNameAscExpiryDateAsc();

        @Query("select b from StockBatch b where b.quantity > 0 and b.expiryDate is not null and b.expiryDate <= :until order by b.expiryDate")
        List<StockBatch> expiringBy(@Param("until") LocalDate until);
    }

    public record ItemSummary(String itemName, String category, String unit, int totalQuantity, int usableQuantity,
                              int reorderLevel, boolean lowStock, LocalDate nearestExpiry, int batches) {
    }

    public record DispenseLine(String batchNo, int quantity, LocalDate expiryDate, BigDecimal unitPrice) {
    }

    public record DispenseResult(String itemName, int quantity, List<DispenseLine> lines, BigDecimal totalPrice) {
    }

    public record Alerts(List<ItemSummary> lowStock, List<StockBatch> expired, List<StockBatch> expiringIn30Days) {
    }

    private final StockRepository repo;
    private final AuditService audit;
    private final NotificationService notifications;

    PharmacyService(StockRepository repo, AuditService audit, NotificationService notifications) {
        this.repo = repo;
        this.audit = audit;
        this.notifications = notifications;
    }

    @Transactional
    public StockBatch receive(StockBatch batch) {
        StockBatch saved = repo.save(batch);
        audit.record("STOCK_IN", "StockBatch", saved.getId(), saved.getItemName() + " x" + saved.getQuantity());
        return saved;
    }

    public List<ItemSummary> summary() {
        LocalDate today = LocalDate.now();
        Map<String, List<StockBatch>> byItem = new LinkedHashMap<>();
        repo.findAllByOrderByItemNameAscExpiryDateAsc()
            .forEach(b -> byItem.computeIfAbsent(b.getItemName(), k -> new ArrayList<>()).add(b));
        List<ItemSummary> out = new ArrayList<>();
        byItem.forEach((name, batches) -> {
            int total = batches.stream().mapToInt(StockBatch::getQuantity).sum();
            int usable = batches.stream().filter(b -> b.getExpiryDate() == null || !b.getExpiryDate().isBefore(today))
                .mapToInt(StockBatch::getQuantity).sum();
            int reorder = batches.stream().mapToInt(StockBatch::getReorderLevel).max().orElse(0);
            LocalDate nearest = batches.stream().filter(b -> b.getQuantity() > 0 && b.getExpiryDate() != null)
                .map(StockBatch::getExpiryDate).min(LocalDate::compareTo).orElse(null);
            StockBatch first = batches.get(0);
            out.add(new ItemSummary(name, first.getCategory().name(), first.getUnit(), total, usable, reorder,
                usable <= reorder, nearest, batches.size()));
        });
        return out;
    }

    /** Takes stock from the batches that expire first. Fails without changing anything if stock is short. */
    @Transactional
    public DispenseResult dispense(String itemName, int quantity, Long patientId) {
        List<StockBatch> batches = repo.usableBatchesFefo(itemName.trim(), LocalDate.now());
        int available = batches.stream().mapToInt(StockBatch::getQuantity).sum();
        if (available < quantity) {
            throw new ApiException(HttpStatus.CONFLICT,
                "Not enough usable stock of " + itemName + ": need " + quantity + ", have " + available);
        }
        int left = quantity;
        List<DispenseLine> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (StockBatch b : batches) {
            if (left == 0) {
                break;
            }
            int take = Math.min(left, b.quantity);
            b.quantity -= take;
            left -= take;
            lines.add(new DispenseLine(b.getBatchNo(), take, b.getExpiryDate(), b.getUnitPrice()));
            total = total.add(b.getUnitPrice().multiply(BigDecimal.valueOf(take)));
        }
        boolean controlled = batches.stream().anyMatch(StockBatch::isControlledSubstance);
        audit.record(controlled ? "DISPENSE_CONTROLLED" : "DISPENSE", "Patient", patientId,
            itemName + " x" + quantity);
        return new DispenseResult(itemName, quantity, lines, total);
    }

    public Alerts alerts() {
        LocalDate today = LocalDate.now();
        List<StockBatch> soon = repo.expiringBy(today.plusDays(30));
        return new Alerts(summary().stream().filter(ItemSummary::lowStock).toList(),
            soon.stream().filter(b -> b.getExpiryDate().isBefore(today)).toList(),
            soon.stream().filter(b -> !b.getExpiryDate().isBefore(today)).toList());
    }

    /** Daily low-stock and expiry alerts for the pharmacist. */
    @Scheduled(cron = "0 0 7 * * *")
    @Transactional
    public void dailyAlerts() {
        Alerts a = alerts();
        String day = LocalDate.now().toString();
        if (!a.lowStock().isEmpty()) {
            notifications.notifyOnce("PHARMACIST", "LOW_STOCK", null,
                a.lowStock().size() + " item(s) at or below reorder level (" + day + ")");
        }
        if (!a.expired().isEmpty() || !a.expiringIn30Days().isEmpty()) {
            notifications.notifyOnce("PHARMACIST", "STOCK_EXPIRY", null, a.expired().size() + " expired and "
                + a.expiringIn30Days().size() + " expiring batch(es) (" + day + ")");
        }
    }
}
