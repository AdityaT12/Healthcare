package com.hms.patient;

import java.time.LocalDate;
import java.time.Period;

import com.hms.common.Auditable;
import com.hms.common.BloodGroup;

import com.hms.security.PhiEncryptor;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** Patient master record. Replaces the legacy patient / patient_inside / patient_outside tables. */
@Entity
@Table(name = "patient", indexes = {
    @Index(name = "idx_patient_name", columnList = "lastName,firstName"),
    @Index(name = "idx_patient_phone", columnList = "phone")})
public class Patient extends Auditable {

    public enum Gender { MALE, FEMALE, OTHER, UNKNOWN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Medical record number, for example MRN-000042. */
    @Column(unique = true, length = 20)
    private String mrn;

    @Column(nullable = false, length = 60)
    private String firstName;

    @Column(nullable = false, length = 60)
    private String lastName;

    @Column(nullable = false)
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Gender gender = Gender.UNKNOWN;

    @Column(length = 20)
    private String phone;

    @Column(length = 254)
    private String email;

    @Convert(converter = PhiEncryptor.class) // encrypted at rest
    @Column(length = 1000)
    private String address;

    @Enumerated(EnumType.STRING)
    @Column(length = 12)
    private BloodGroup bloodGroup;

    /** Comma-separated allergy list, for example "penicillin, peanuts". Used for prescription safety checks. */
    @Column(length = 500)
    private String allergies;

    @Convert(converter = PhiEncryptor.class) // encrypted at rest
    @Column(length = 1000)
    private String chronicConditions;

    @Column(length = 100)
    private String emergencyContactName;

    @Column(length = 20)
    private String emergencyContactPhone;

    @Column(length = 100)
    private String insuranceProvider;

    @Convert(converter = PhiEncryptor.class) // encrypted at rest
    @Column(length = 1000)
    private String insurancePolicyNumber;

    /** Fraction of eligible charges the insurer pays, for example 0.80. */
    @Column(precision = 4, scale = 2)
    private java.math.BigDecimal insuranceCoverage;

    /** The patient agreed to SMS/email reminders. */
    @Column(nullable = false)
    private boolean consentToContact;

    /** The patient agreed to share records with other providers (FHIR export). */
    @Column(nullable = false)
    private boolean consentToShare;

    /** Restricted record (VIP or employee-patient): even the care team needs break-the-glass access. */
    @Column(nullable = false)
    private boolean restricted;

    @Column(nullable = false)
    private boolean active = true;

    protected Patient() {
    }

    public Patient(String firstName, String lastName, LocalDate dateOfBirth, Gender gender) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.dateOfBirth = dateOfBirth;
        this.gender = gender;
    }

    public int age() {
        return Period.between(dateOfBirth, LocalDate.now()).getYears();
    }

    public String fullName() {
        return firstName + " " + lastName;
    }

    void assignMrn() {
        this.mrn = String.format("MRN-%06d", id);
    }

    public Long getId() { return id; }
    public String getMrn() { return mrn; }
    public String getFirstName() { return firstName; }
    public void setFirstName(String v) { firstName = v; }
    public String getLastName() { return lastName; }
    public void setLastName(String v) { lastName = v; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate v) { dateOfBirth = v; }
    public Gender getGender() { return gender; }
    public void setGender(Gender v) { gender = v; }
    public String getPhone() { return phone; }
    public void setPhone(String v) { phone = v; }
    public String getEmail() { return email; }
    public void setEmail(String v) { email = v; }
    public String getAddress() { return address; }
    public void setAddress(String v) { address = v; }
    public BloodGroup getBloodGroup() { return bloodGroup; }
    public void setBloodGroup(BloodGroup v) { bloodGroup = v; }
    public String getAllergies() { return allergies; }
    public void setAllergies(String v) { allergies = v; }
    public String getChronicConditions() { return chronicConditions; }
    public void setChronicConditions(String v) { chronicConditions = v; }
    public String getEmergencyContactName() { return emergencyContactName; }
    public void setEmergencyContactName(String v) { emergencyContactName = v; }
    public String getEmergencyContactPhone() { return emergencyContactPhone; }
    public void setEmergencyContactPhone(String v) { emergencyContactPhone = v; }
    public String getInsuranceProvider() { return insuranceProvider; }
    public void setInsuranceProvider(String v) { insuranceProvider = v; }
    public String getInsurancePolicyNumber() { return insurancePolicyNumber; }
    public void setInsurancePolicyNumber(String v) { insurancePolicyNumber = v; }
    public java.math.BigDecimal getInsuranceCoverage() { return insuranceCoverage; }
    public void setInsuranceCoverage(java.math.BigDecimal v) { insuranceCoverage = v; }
    public boolean isConsentToContact() { return consentToContact; }
    public void setConsentToContact(boolean v) { consentToContact = v; }
    public boolean isConsentToShare() { return consentToShare; }
    public void setConsentToShare(boolean v) { consentToShare = v; }
    public boolean isRestricted() { return restricted; }
    public void setRestricted(boolean v) { restricted = v; }
    public boolean isActive() { return active; }
    public void setActive(boolean v) { active = v; }
}
