package com.hms.bloodbank;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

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
import com.hms.common.BloodGroup;
import com.hms.common.CurrentUser;
import com.hms.notification.NotificationService;
import com.hms.patient.Patient;
import com.hms.patient.PatientService;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Blood bank: donors, unit inventory per component, compatibility rules per component,
 * FEFO (first-expiry-first-out) selection, expiry blocking and a two-person check on issue.
 */
@Service
@Transactional(readOnly = true)
public class BloodBankService {

    public enum Component {
        RED_CELLS(42), PLASMA(365), PLATELETS(5);

        /** Typical shelf life in days. Local SOPs govern; change here or make it configuration. */
        final int shelfLifeDays;

        Component(int days) {
            this.shelfLifeDays = days;
        }
    }

    public enum UnitStatus { AVAILABLE, RESERVED, ISSUED, DISCARDED }

    @Entity(name = "Donor")
    @Table(name = "blood_donor")
    public static class Donor extends Auditable {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false, length = 100) private String fullName;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private BloodGroup bloodGroup;
        @Column(length = 20) private String phone;
        @Column(nullable = false) private LocalDate dateOfBirth;
        private LocalDate lastDonationDate;
        protected Donor() { }
        public Donor(String name, BloodGroup group, String phone, LocalDate dob) {
            fullName = name; bloodGroup = group; this.phone = phone; dateOfBirth = dob;
        }
        public Long getId() { return id; }
        public String getFullName() { return fullName; }
        public BloodGroup getBloodGroup() { return bloodGroup; }
        public String getPhone() { return phone; }
        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public LocalDate getLastDonationDate() { return lastDonationDate; }
        /** Whole-blood donors wait 56 days between donations and must be 18-65. */
        public LocalDate nextEligibleDate() {
            return lastDonationDate == null ? LocalDate.MIN : lastDonationDate.plusDays(56);
        }
        public boolean isEligible(LocalDate today) {
            long age = ChronoUnit.YEARS.between(dateOfBirth, today);
            return age >= 18 && age <= 65 && !today.isBefore(nextEligibleDate());
        }
    }

    @Entity(name = "BloodUnit")
    @Table(name = "blood_unit")
    public static class BloodUnit extends Auditable {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false, unique = true, length = 20) private String unitNumber;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private BloodGroup bloodGroup;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Component component;
        private Long donorId;
        @Column(nullable = false) private LocalDate collectedOn;
        @Column(nullable = false) private LocalDate expiresOn;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private UnitStatus status = UnitStatus.AVAILABLE;
        private Long issuedToPatientId;
        @Column(length = 254) private String issuedBy;
        @Column(length = 254) private String verifiedBy;
        @Column(length = 300) private String discardReason;
        protected BloodUnit() { }
        public BloodUnit(String unitNumber, BloodGroup group, Component component, Long donorId, LocalDate collectedOn) {
            this.unitNumber = unitNumber; bloodGroup = group; this.component = component; this.donorId = donorId;
            this.collectedOn = collectedOn; this.expiresOn = collectedOn.plusDays(component.shelfLifeDays);
        }
        public Long getId() { return id; }
        public String getUnitNumber() { return unitNumber; }
        public BloodGroup getBloodGroup() { return bloodGroup; }
        public Component getComponent() { return component; }
        public Long getDonorId() { return donorId; }
        public LocalDate getCollectedOn() { return collectedOn; }
        public LocalDate getExpiresOn() { return expiresOn; }
        public UnitStatus getStatus() { return status; }
        public Long getIssuedToPatientId() { return issuedToPatientId; }
        public String getIssuedBy() { return issuedBy; }
        public String getVerifiedBy() { return verifiedBy; }
        public String getDiscardReason() { return discardReason; }
    }

    public interface DonorRepository extends JpaRepository<Donor, Long> {
        List<Donor> findByBloodGroupOrderByFullName(BloodGroup group);
    }

    public interface UnitRepository extends JpaRepository<BloodUnit, Long> {
        @Query("""
            select u from BloodUnit u
            where u.status = 'AVAILABLE' and u.component = :component and u.bloodGroup in :groups
              and u.expiresOn >= :today
            order by u.expiresOn asc""")
        List<BloodUnit> compatibleAvailable(@Param("component") Component component,
                                            @Param("groups") Set<BloodGroup> groups, @Param("today") LocalDate today);

        List<BloodUnit> findByStatus(UnitStatus status);

        @Query("select u from BloodUnit u where u.status = 'AVAILABLE' and u.expiresOn < :today")
        List<BloodUnit> expiredButAvailable(@Param("today") LocalDate today);

        @Query("select u from BloodUnit u where u.status = 'AVAILABLE' and u.expiresOn between :today and :until order by u.expiresOn")
        List<BloodUnit> expiringBetween(@Param("today") LocalDate today, @Param("until") LocalDate until);

        long countByStatus(UnitStatus status);
    }

    /**
     * Donor groups compatible with a recipient, per component.
     * Red cells: recipient must not have antibodies to donor antigens (O- universal donor).
     * Plasma: the reverse (AB plasma is universal). Rh does not matter for plasma.
     * Platelets: ABO plasma-compatible, and Rh-negative recipients get Rh-negative units.
     */
    public static Set<BloodGroup> compatibleDonors(BloodGroup recipient, Component component) {
        return switch (component) {
            case RED_CELLS -> recipient.compatibleDonors();
            case PLASMA -> plasmaDonors(recipient, false);
            case PLATELETS -> plasmaDonors(recipient, recipient.name().endsWith("_NEG"));
        };
    }

    private static Set<BloodGroup> plasmaDonors(BloodGroup recipient, boolean rhNegativeOnly) {
        String abo = recipient.name().substring(0, recipient.name().indexOf('_'));
        Set<String> donorAbo = switch (abo) {
            case "O" -> Set.of("O", "A", "B", "AB");
            case "A" -> Set.of("A", "AB");
            case "B" -> Set.of("B", "AB");
            default -> Set.of("AB");
        };
        Set<BloodGroup> out = EnumSet.noneOf(BloodGroup.class);
        for (BloodGroup g : BloodGroup.values()) {
            String gAbo = g.name().substring(0, g.name().indexOf('_'));
            if (donorAbo.contains(gAbo) && (!rhNegativeOnly || g.name().endsWith("_NEG"))) {
                out.add(g);
            }
        }
        return out;
    }

    private final DonorRepository donors;
    private final UnitRepository units;
    private final PatientService patients;
    private final NotificationService notifications;
    private final AuditService audit;

    BloodBankService(DonorRepository donors, UnitRepository units, PatientService patients,
                     NotificationService notifications, AuditService audit) {
        this.donors = donors;
        this.units = units;
        this.patients = patients;
        this.notifications = notifications;
        this.audit = audit;
    }

    @Transactional
    public Donor registerDonor(Donor d) {
        return donors.save(d);
    }

    public List<Donor> donors(BloodGroup group) {
        return group == null ? donors.findAll() : donors.findByBloodGroupOrderByFullName(group);
    }

    /** Records a donation: checks eligibility, then makes one unit per requested component. */
    @Transactional
    public List<BloodUnit> donate(Long donorId, Set<Component> components) {
        Donor d = donors.findById(donorId).orElseThrow(() -> ApiException.notFound("Donor", donorId));
        LocalDate today = LocalDate.now();
        if (!d.isEligible(today)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                "Donor is not eligible (age 18-65, 56 days between donations). Next date: " + d.nextEligibleDate());
        }
        d.lastDonationDate = today;
        List<BloodUnit> made = components.stream().map(c -> units.save(new BloodUnit(
            "U" + System.currentTimeMillis() % 100_000_000 + c.name().charAt(0) + c.ordinal(),
            d.getBloodGroup(), c, d.getId(), today))).toList();
        audit.record("DONATION", "Donor", donorId, made.size() + " unit(s)");
        return made;
    }

    @Transactional
    public BloodUnit addUnit(BloodUnit u) {
        return units.save(u);
    }

    /** Compatible, unexpired units, soonest-expiring first (FEFO). */
    public List<BloodUnit> findCompatible(Long patientId, Component component) {
        Patient p = patients.load(patientId);
        if (p.getBloodGroup() == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Type the patient's blood group first");
        }
        return units.compatibleAvailable(component, compatibleDonors(p.getBloodGroup(), component), LocalDate.now());
    }

    /**
     * Issues a unit. Blocks expired or incompatible units and needs a second staff member (verifiedBy)
     * for the bedside two-person check.
     */
    @Transactional
    public BloodUnit issue(Long unitId, Long patientId, String verifiedBy) {
        BloodUnit u = units.findById(unitId).orElseThrow(() -> ApiException.notFound("Blood unit", unitId));
        Patient p = patients.load(patientId);
        if (u.status != UnitStatus.AVAILABLE && u.status != UnitStatus.RESERVED) {
            throw ApiException.conflict("Unit is " + u.status);
        }
        if (u.expiresOn.isBefore(LocalDate.now())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Unit expired on " + u.expiresOn);
        }
        if (p.getBloodGroup() == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Patient blood group unknown");
        }
        if (!compatibleDonors(p.getBloodGroup(), u.component).contains(u.bloodGroup)) {
            audit.record("BLOOD_ISSUE_BLOCKED", "Patient", patientId, u.unitNumber + " incompatible");
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INCOMPATIBLE: " + u.bloodGroup.label() + " "
                + u.component + " for a " + p.getBloodGroup().label() + " patient");
        }
        if (verifiedBy == null || verifiedBy.isBlank() || verifiedBy.equalsIgnoreCase(CurrentUser.username())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "A second staff member must verify (verifiedBy)");
        }
        u.status = UnitStatus.ISSUED;
        u.issuedToPatientId = patientId;
        u.issuedBy = CurrentUser.username();
        u.verifiedBy = verifiedBy;
        audit.record("BLOOD_ISSUE", "Patient", patientId, u.unitNumber + " " + u.bloodGroup.label() + " " + u.component);
        return u;
    }

    @Transactional
    public BloodUnit discard(Long unitId, String reason) {
        BloodUnit u = units.findById(unitId).orElseThrow(() -> ApiException.notFound("Blood unit", unitId));
        if (u.status == UnitStatus.ISSUED) {
            throw ApiException.conflict("Unit already issued");
        }
        u.status = UnitStatus.DISCARDED;
        u.discardReason = reason;
        return u;
    }

    /** Stock by group and component (available, unexpired units only). */
    public Map<String, Map<String, Long>> inventory() {
        Map<String, Map<String, Long>> out = new TreeMap<>();
        LocalDate today = LocalDate.now();
        for (BloodUnit u : units.findByStatus(UnitStatus.AVAILABLE)) {
            if (!u.expiresOn.isBefore(today)) {
                out.computeIfAbsent(u.component.name(), c -> new TreeMap<>())
                    .merge(u.bloodGroup.label(), 1L, Long::sum);
            }
        }
        return out;
    }

    public List<BloodUnit> expiringWithin(int days) {
        LocalDate today = LocalDate.now();
        return units.expiringBetween(today, today.plusDays(days));
    }

    /** Daily: discard expired units automatically and warn about units expiring in 3 days. */
    @Scheduled(cron = "0 15 6 * * *")
    @Transactional
    public void dailyExpiryCheck() {
        LocalDate today = LocalDate.now();
        for (BloodUnit u : units.expiredButAvailable(today)) {
            u.status = UnitStatus.DISCARDED;
            u.discardReason = "Expired " + u.expiresOn;
        }
        int soon = units.expiringBetween(today, today.plusDays(3)).size();
        if (soon > 0) {
            notifications.notifyOnce("LAB_TECH", "BLOOD_EXPIRY", null,
                soon + " blood unit(s) expire within 3 days (" + today + ")");
        }
    }
}
