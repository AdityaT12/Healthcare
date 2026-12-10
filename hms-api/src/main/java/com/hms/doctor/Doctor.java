package com.hms.doctor;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import com.hms.common.Auditable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A doctor and the weekly schedule template used to build appointment slots. */
@Entity
@Table(name = "doctor")
public class Doctor extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Link to the doctor's staff login (used for care-team access checks). */
    private Long staffUserId;

    @Column(nullable = false, length = 100) private String fullName;
    @Column(nullable = false, length = 80) private String specialization;
    @Column(nullable = false, length = 80) private String department;
    @Column(length = 30) private String licenseNumber;
    @Column(length = 20) private String phone;
    @Column(nullable = false, precision = 10, scale = 2) private BigDecimal consultationFee;
    @Column(nullable = false) private LocalTime workStart;
    @Column(nullable = false) private LocalTime workEnd;
    @Column(nullable = false) private int slotMinutes;
    /** Comma-separated days, for example MONDAY,TUESDAY. */
    @Column(nullable = false, length = 80) private String workingDays;
    @Column(nullable = false) private boolean telemedicineEnabled;
    @Column(nullable = false) private boolean active = true;

    protected Doctor() {
    }

    public Doctor(String fullName, String specialization, String department, BigDecimal fee, LocalTime start,
                  LocalTime end, int slotMinutes, Set<DayOfWeek> days) {
        this.fullName = fullName;
        this.specialization = specialization;
        this.department = department;
        this.consultationFee = fee;
        this.workStart = start;
        this.workEnd = end;
        this.slotMinutes = slotMinutes;
        setWorkingDays(days);
    }

    public Set<DayOfWeek> workingDaySet() {
        if (workingDays == null || workingDays.isBlank()) {
            return EnumSet.noneOf(DayOfWeek.class);
        }
        return Arrays.stream(workingDays.split(",")).map(String::trim).map(DayOfWeek::valueOf)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }

    public void setWorkingDays(Set<DayOfWeek> days) {
        this.workingDays = days.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    }

    public Long getId() { return id; }
    public Long getStaffUserId() { return staffUserId; }
    public void setStaffUserId(Long v) { staffUserId = v; }
    public String getFullName() { return fullName; }
    public void setFullName(String v) { fullName = v; }
    public String getSpecialization() { return specialization; }
    public void setSpecialization(String v) { specialization = v; }
    public String getDepartment() { return department; }
    public void setDepartment(String v) { department = v; }
    public String getLicenseNumber() { return licenseNumber; }
    public void setLicenseNumber(String v) { licenseNumber = v; }
    public String getPhone() { return phone; }
    public void setPhone(String v) { phone = v; }
    public BigDecimal getConsultationFee() { return consultationFee; }
    public void setConsultationFee(BigDecimal v) { consultationFee = v; }
    public LocalTime getWorkStart() { return workStart; }
    public void setWorkStart(LocalTime v) { workStart = v; }
    public LocalTime getWorkEnd() { return workEnd; }
    public void setWorkEnd(LocalTime v) { workEnd = v; }
    public int getSlotMinutes() { return slotMinutes; }
    public void setSlotMinutes(int v) { slotMinutes = v; }
    public boolean isTelemedicineEnabled() { return telemedicineEnabled; }
    public void setTelemedicineEnabled(boolean v) { telemedicineEnabled = v; }
    public boolean isActive() { return active; }
    public void setActive(boolean v) { active = v; }
}
