package com.hms.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.hms.appointment.Appointment;
import com.hms.appointment.AppointmentService;
import com.hms.billing.BillingService;
import com.hms.bloodbank.BloodBankService;
import com.hms.clinical.ClinicalService;
import com.hms.common.CurrentUser;
import com.hms.common.Roles;
import com.hms.lab.LabService;
import com.hms.notification.NotificationService;
import com.hms.patient.PatientService;
import com.hms.pharmacy.PharmacyService;
import com.hms.ward.WardService;
import com.hms.ward.WardService.Occupancy;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Transactional(readOnly = true)
@RequestMapping("/api/v1/dashboard")
@Tag(name = "Dashboard", description = "One call with the hospital's key numbers")
public class DashboardController {

    public record Dashboard(LocalDate date, long activePatients, Map<String, Long> appointmentsToday,
                            Occupancy beds, long labOrdersPending, long criticalResultsUnacknowledged,
                            long news2HighRiskLast24h, int lowStockItems, int expiringStockBatches,
                            Map<String, Map<String, Long>> bloodInventory, int bloodUnitsExpiringIn3Days,
                            BigDecimal billedToday, int outstandingInvoices, long myUnreadAlerts) {
    }

    private final PatientService patients;
    private final AppointmentService appointments;
    private final WardService wards;
    private final LabService lab;
    private final ClinicalService clinical;
    private final PharmacyService pharmacy;
    private final BloodBankService blood;
    private final BillingService billing;
    private final NotificationService notifications;

    DashboardController(PatientService patients, AppointmentService appointments, WardService wards, LabService lab,
                        ClinicalService clinical, PharmacyService pharmacy, BloodBankService blood,
                        BillingService billing, NotificationService notifications) {
        this.patients = patients;
        this.appointments = appointments;
        this.wards = wards;
        this.lab = lab;
        this.clinical = clinical;
        this.pharmacy = pharmacy;
        this.blood = blood;
        this.billing = billing;
        this.notifications = notifications;
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_STAFF)
    @Operation(summary = "Census, appointments, beds, lab, NEWS2, stock, blood and revenue at a glance")
    public Dashboard dashboard() {
        LocalDate today = LocalDate.now();
        Map<String, Long> appts = new LinkedHashMap<>();
        for (Appointment.Status s : Appointment.Status.values()) {
            appts.put(s.name(), 0L);
        }
        appointments.schedule(today, null, null).stream()
            .collect(Collectors.groupingBy(a -> a.getStatus().name(), Collectors.counting()))
            .forEach(appts::put);
        var stockAlerts = pharmacy.alerts();
        boolean finance = CurrentUser.hasRole("ADMIN") || CurrentUser.hasRole("BILLING");
        String role = CurrentUser.jwt().map(j -> j.getClaimAsStringList("roles").get(0)).orElse("");
        return new Dashboard(today, patients.countActive(), appts, wards.occupancy(), lab.worklist().size(),
            lab.unacknowledgedCritical().size(), clinical.highRiskLast24h().stream()
                .map(v -> v.getPatientId()).distinct().count(),
            stockAlerts.lowStock().size(), stockAlerts.expired().size() + stockAlerts.expiringIn30Days().size(),
            blood.inventory(), blood.expiringWithin(3).size(),
            finance ? billing.billedToday() : null, finance ? billing.outstanding().size() : 0,
            notifications.unreadFor(role));
    }
}
