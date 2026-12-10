package com.hms.config;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import com.hms.ambulance.AmbulanceController.Ambulance;
import com.hms.ambulance.AmbulanceController.AmbulanceRepository;
import com.hms.ambulance.AmbulanceController.Type;
import com.hms.bloodbank.BloodBankService.BloodUnit;
import com.hms.bloodbank.BloodBankService.Component;
import com.hms.bloodbank.BloodBankService.Donor;
import com.hms.bloodbank.BloodBankService.DonorRepository;
import com.hms.bloodbank.BloodBankService.UnitRepository;
import com.hms.common.BloodGroup;
import com.hms.doctor.Doctor;
import com.hms.doctor.DoctorController.DoctorRepository;
import com.hms.lab.LabService.LabTest;
import com.hms.lab.LabService.LabTestRepository;
import com.hms.patient.Patient;
import com.hms.patient.PatientService;
import com.hms.patient.PatientService.PatientRequest;
import com.hms.pharmacy.PharmacyService.Category;
import com.hms.pharmacy.PharmacyService.StockBatch;
import com.hms.pharmacy.PharmacyService.StockRepository;
import com.hms.security.StaffRepository;
import com.hms.security.StaffUser;
import com.hms.security.StaffUser.Role;
import com.hms.ward.WardService;
import com.hms.ward.WardService.BedType;

/**
 * Loads SYNTHETIC demo data on an empty database. No real patient data is ever used.
 * Turn off with HMS_SEED_DATA=false.
 */
@Configuration
@ConditionalOnProperty(name = "hms.seed.enabled", havingValue = "true")
class DataSeeder {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    @Bean
    ApplicationRunner seed(StaffRepository staff, DoctorRepository doctors, WardService wards, LabTestRepository tests,
                           StockRepository stock, DonorRepository donors, UnitRepository units,
                           AmbulanceRepository ambulances, PatientService patients, PasswordEncoder encoder,
                           AppProperties props, TransactionTemplate tx) {
        return args -> tx.executeWithoutResult(status -> {
            if (staff.count() > 0) {
                return;
            }
            String hash = encoder.encode(props.seed().adminPassword());
            staff.save(new StaffUser("System Admin", "admin@hms.local", hash, Role.ADMIN));
            StaffUser drMehta = staff.save(new StaffUser("Dr. Asha Mehta", "doctor@hms.local", hash, Role.DOCTOR));
            StaffUser drRao = staff.save(new StaffUser("Dr. Vikram Rao", "doctor2@hms.local", hash, Role.DOCTOR));
            staff.save(new StaffUser("Nurse Priya Nair", "nurse@hms.local", hash, Role.NURSE));
            staff.save(new StaffUser("Rahul Front Desk", "reception@hms.local", hash, Role.RECEPTIONIST));
            staff.save(new StaffUser("Lab Tech Sunil", "lab@hms.local", hash, Role.LAB_TECH));
            staff.save(new StaffUser("Lab Tech Meera", "lab2@hms.local", hash, Role.LAB_TECH));
            staff.save(new StaffUser("Pharmacist Anil", "pharmacy@hms.local", hash, Role.PHARMACIST));
            staff.save(new StaffUser("Billing Kavya", "billing@hms.local", hash, Role.BILLING));

            var weekdays = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY);
            Doctor d1 = new Doctor("Dr. Asha Mehta", "Cardiology", "Cardiology", new BigDecimal("800.00"),
                LocalTime.of(9, 0), LocalTime.of(17, 0), 20, EnumSet.allOf(DayOfWeek.class));
            d1.setStaffUserId(drMehta.getId());
            d1.setTelemedicineEnabled(true);
            d1.setLicenseNumber("MCI-10234");
            doctors.save(d1);
            Doctor d2 = new Doctor("Dr. Vikram Rao", "General Medicine", "General Medicine", new BigDecimal("500.00"),
                LocalTime.of(8, 0), LocalTime.of(14, 0), 15, weekdays);
            d2.setStaffUserId(drRao.getId());
            doctors.save(d2);
            doctors.save(new Doctor("Dr. Neha Kapoor", "Paediatrics", "Paediatrics", new BigDecimal("600.00"),
                LocalTime.of(10, 0), LocalTime.of(18, 0), 20, weekdays));
            doctors.save(new Doctor("Dr. Arjun Singh", "Orthopaedics", "Orthopaedics", new BigDecimal("700.00"),
                LocalTime.of(9, 0), LocalTime.of(15, 0), 30, weekdays));

            for (int i = 1; i <= 6; i++) {
                wards.addBed("General-A", "G" + i, BedType.GENERAL, new BigDecimal("1500.00"));
            }
            for (int i = 1; i <= 3; i++) {
                wards.addBed("Private-B", "P" + i, BedType.PRIVATE, new BigDecimal("4500.00"));
            }
            for (int i = 1; i <= 4; i++) {
                wards.addBed("ICU", "I" + i, BedType.ICU, new BigDecimal("12000.00"));
            }
            wards.addBed("Isolation", "X1", BedType.ISOLATION, new BigDecimal("6000.00"));

            // LOINC-coded tests with adult reference and critical ranges (illustrative; labs set their own).
            tests.save(new LabTest("2345-7", "Glucose", "mg/dL", "70", "99", "40", "450", "150.00"));
            tests.save(new LabTest("2823-3", "Potassium", "mmol/L", "3.5", "5.1", "2.5", "6.5", "200.00"));
            tests.save(new LabTest("2951-2", "Sodium", "mmol/L", "135", "145", "120", "160", "200.00"));
            tests.save(new LabTest("718-7", "Hemoglobin", "g/dL", "12.0", "17.5", "7.0", "20.0", "180.00"));
            tests.save(new LabTest("6690-2", "WBC count", "10*3/uL", "4.5", "11.0", "2.0", "30.0", "180.00"));
            tests.save(new LabTest("777-3", "Platelet count", "10*3/uL", "150", "400", "20", "1000", "180.00"));
            tests.save(new LabTest("2160-0", "Creatinine", "mg/dL", "0.6", "1.3", null, "10.0", "250.00"));
            tests.save(new LabTest("1988-5", "C-reactive protein", "mg/L", null, "10", null, null, "400.00"));

            LocalDate today = LocalDate.now();
            stock.save(new StockBatch("Paracetamol 500mg", Category.MEDICINE, "PCM-2401", 400, "tablet",
                new BigDecimal("1.50"), today.plusMonths(14), 200, false));
            stock.save(new StockBatch("Paracetamol 500mg", Category.MEDICINE, "PCM-2312", 60, "tablet",
                new BigDecimal("1.40"), today.plusDays(20), 200, false));
            stock.save(new StockBatch("Amoxicillin 500mg", Category.MEDICINE, "AMX-2402", 120, "capsule",
                new BigDecimal("6.00"), today.plusMonths(10), 100, false));
            stock.save(new StockBatch("Morphine 10mg/ml", Category.MEDICINE, "MOR-2405", 20, "ampoule",
                new BigDecimal("45.00"), today.plusMonths(8), 10, true));
            stock.save(new StockBatch("Insulin Glargine", Category.MEDICINE, "INS-2310", 8, "pen",
                new BigDecimal("650.00"), today.plusMonths(3), 15, false));
            stock.save(new StockBatch("Surgical gloves (M)", Category.CONSUMABLE, "GLV-01", 900, "pair",
                new BigDecimal("8.00"), today.plusYears(3), 300, false));
            stock.save(new StockBatch("IV cannula 20G", Category.CONSUMABLE, "CAN-20", 40, "piece",
                new BigDecimal("35.00"), today.plusYears(2), 100, false));

            donors.save(new Donor("Ravi Kumar", BloodGroup.O_NEG, "+91 90000 00001", LocalDate.of(1990, 4, 2)));
            donors.save(new Donor("Sara Thomas", BloodGroup.A_POS, "+91 90000 00002", LocalDate.of(1988, 9, 15)));
            int n = 1;
            for (BloodGroup g : BloodGroup.values()) {
                units.save(new BloodUnit(String.format("U%06d", n++), g, Component.RED_CELLS, null, today.minusDays(10)));
                units.save(new BloodUnit(String.format("U%06d", n++), g, Component.PLASMA, null, today.minusDays(30)));
            }
            units.save(new BloodUnit(String.format("U%06d", n++), BloodGroup.O_POS, Component.PLATELETS, null, today.minusDays(3)));

            ambulances.save(new Ambulance("KA-01-AM-1001", Type.ALS, "Mohan Das", "+91 90000 11111"));
            ambulances.save(new Ambulance("KA-01-AM-1002", Type.BLS, "Imran Shaikh", "+91 90000 22222"));
            ambulances.save(new Ambulance("KA-01-AM-1003", Type.BLS, "Joseph P", "+91 90000 33333"));

            patients.create(new PatientRequest("Rohan", "Sharma", LocalDate.of(1985, 3, 12), Patient.Gender.MALE,
                "+91 98765 43210", "rohan@example.com", "12 MG Road, Bengaluru", BloodGroup.B_POS, "penicillin",
                "Hypertension", "Anita Sharma", "+91 98765 00000", "Star Health", "SH-778899",
                new BigDecimal("0.80"), true, true, false), true);
            patients.create(new PatientRequest("Meena", "Iyer", LocalDate.of(1952, 11, 3), Patient.Gender.FEMALE,
                "+91 98111 22233", null, "4 Lake View, Chennai", BloodGroup.O_NEG, "sulfa, aspirin",
                "Type 2 diabetes, CKD stage 3", "Karthik Iyer", "+91 98111 00000", null, null, null, true, false, false), true);
            patients.create(new PatientRequest("Aarav", "Gupta", LocalDate.of(2018, 6, 20), Patient.Gender.MALE,
                "+91 99000 11122", null, "9 Park Street, Kolkata", BloodGroup.A_POS, null, null,
                "Pooja Gupta", "+91 99000 11122", "HDFC Ergo", "HE-1122", new BigDecimal("0.70"), true, true, false), true);
            log.info("Seeded SYNTHETIC demo data. Staff logins: admin@, doctor@, doctor2@, nurse@, reception@, lab@, "
                + "lab2@, pharmacy@, billing@hms.local (password = HMS_ADMIN_PASSWORD)");
        });
    }
}
