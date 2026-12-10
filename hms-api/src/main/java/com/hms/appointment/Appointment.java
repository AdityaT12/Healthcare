package com.hms.appointment;

import java.time.LocalDateTime;

import com.hms.common.Auditable;
import com.hms.doctor.Doctor;
import com.hms.patient.Patient;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "appointment", indexes = {
    @Index(name = "idx_appt_doctor_time", columnList = "doctor_id,startTime"),
    @Index(name = "idx_appt_patient", columnList = "patient_id")})
public class Appointment extends Auditable {

    public enum Status {
        BOOKED, CHECKED_IN, IN_PROGRESS, COMPLETED, CANCELLED, NO_SHOW;

        boolean blocksSlot() {
            return this != CANCELLED && this != NO_SHOW;
        }
    }

    public enum Mode { IN_PERSON, TELEMEDICINE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id")
    private Patient patient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id")
    private Doctor doctor;

    @Column(nullable = false) private LocalDateTime startTime;
    @Column(nullable = false) private LocalDateTime endTime;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Status status = Status.BOOKED;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Mode mode = Mode.IN_PERSON;
    @Column(length = 300) private String reason;
    @Column(length = 300) private String cancelReason;
    /** Secret part of the video-visit link; the link only works during the visit window. */
    @Column(length = 64) private String telemedicineToken;
    @Column(nullable = false) private boolean reminderSent;
    /** Administrative no-show risk (0-100), shown to reception for targeted reminders. */
    @Column(nullable = false) private int noShowRisk;
    private LocalDateTime checkedInAt;

    protected Appointment() {
    }

    Appointment(Patient patient, Doctor doctor, LocalDateTime start, LocalDateTime end, Mode mode, String reason) {
        this.patient = patient;
        this.doctor = doctor;
        this.startTime = start;
        this.endTime = end;
        this.mode = mode;
        this.reason = reason;
    }

    public Long getId() { return id; }
    public Patient getPatient() { return patient; }
    public Doctor getDoctor() { return doctor; }
    public LocalDateTime getStartTime() { return startTime; }
    public LocalDateTime getEndTime() { return endTime; }
    public Status getStatus() { return status; }
    public Mode getMode() { return mode; }
    public String getReason() { return reason; }
    public String getCancelReason() { return cancelReason; }
    public String getTelemedicineToken() { return telemedicineToken; }
    public boolean isReminderSent() { return reminderSent; }
    public int getNoShowRisk() { return noShowRisk; }
    public LocalDateTime getCheckedInAt() { return checkedInAt; }

    void reschedule(LocalDateTime start, LocalDateTime end) { this.startTime = start; this.endTime = end; this.reminderSent = false; }
    void setStatus(Status s) { this.status = s; }
    void setCancelReason(String r) { this.cancelReason = r; }
    void setTelemedicineToken(String t) { this.telemedicineToken = t; }
    void markReminderSent() { this.reminderSent = true; }
    void setNoShowRisk(int r) { this.noShowRisk = r; }
    void setCheckedInAt(LocalDateTime t) { this.checkedInAt = t; }
}
