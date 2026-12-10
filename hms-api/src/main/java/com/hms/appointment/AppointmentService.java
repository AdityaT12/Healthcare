package com.hms.appointment;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hms.appointment.Appointment.Mode;
import com.hms.appointment.Appointment.Status;
import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.doctor.Doctor;
import com.hms.doctor.DoctorController.DoctorRepository;
import com.hms.notification.NotificationService;
import com.hms.patient.Patient;
import com.hms.patient.PatientService;

@Service
@Transactional(readOnly = true)
public class AppointmentService {

    public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

        @Query("""
            select a from Appointment a
            where a.doctor.id = :doctorId and a.status not in ('CANCELLED', 'NO_SHOW')
              and a.startTime < :end and a.endTime > :start and (:excludeId is null or a.id <> :excludeId)""")
        List<Appointment> doctorOverlaps(@Param("doctorId") Long doctorId, @Param("start") LocalDateTime start,
                                         @Param("end") LocalDateTime end, @Param("excludeId") Long excludeId);

        @Query("""
            select a from Appointment a
            where a.patient.id = :patientId and a.status not in ('CANCELLED', 'NO_SHOW')
              and a.startTime < :end and a.endTime > :start and (:excludeId is null or a.id <> :excludeId)""")
        List<Appointment> patientOverlaps(@Param("patientId") Long patientId, @Param("start") LocalDateTime start,
                                          @Param("end") LocalDateTime end, @Param("excludeId") Long excludeId);

        @EntityGraph(attributePaths = {"patient", "doctor"})
        @Query("""
            select a from Appointment a
            where a.startTime >= :from and a.startTime < :to
              and (:doctorId is null or a.doctor.id = :doctorId)
              and (:status is null or a.status = :status)
            order by a.startTime""")
        List<Appointment> schedule(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                   @Param("doctorId") Long doctorId, @Param("status") Status status);

        @EntityGraph(attributePaths = {"doctor"})
        List<Appointment> findByPatientIdOrderByStartTimeDesc(Long patientId);

        long countByPatientIdAndStatus(Long patientId, Status status);

        long countByPatientIdAndStatusIn(Long patientId, Set<Status> statuses);

        @EntityGraph(attributePaths = {"patient", "doctor"})
        @Query("""
            select a from Appointment a
            where a.status = 'BOOKED' and a.reminderSent = false
              and a.startTime > :now and a.startTime <= :until""")
        List<Appointment> dueForReminder(@Param("now") LocalDateTime now, @Param("until") LocalDateTime until);
    }

    public record AvailableSlot(LocalDateTime start, LocalDateTime end) {
    }

    /** Legal status changes. Anything else is rejected with 409. */
    private static final Map<Status, Set<Status>> TRANSITIONS = Map.of(
        Status.BOOKED, Set.of(Status.CHECKED_IN, Status.CANCELLED, Status.NO_SHOW),
        Status.CHECKED_IN, Set.of(Status.IN_PROGRESS, Status.CANCELLED),
        Status.IN_PROGRESS, Set.of(Status.COMPLETED),
        Status.COMPLETED, Set.of(),
        Status.CANCELLED, Set.of(),
        Status.NO_SHOW, Set.of());

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppointmentRepository repo;
    private final DoctorRepository doctors;
    private final PatientService patients;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    AppointmentService(AppointmentRepository repo, DoctorRepository doctors, PatientService patients,
                       NotificationService notifications, AuditService audit, Clock clock) {
        this.repo = repo;
        this.doctors = doctors;
        this.patients = patients;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    /** Free slots for one doctor on one day, from the doctor's weekly template minus booked visits. */
    public List<AvailableSlot> availability(Long doctorId, LocalDate date) {
        Doctor d = doctors.findById(doctorId).filter(Doctor::isActive)
            .orElseThrow(() -> ApiException.notFound("Doctor", doctorId));
        if (!d.workingDaySet().contains(date.getDayOfWeek())) {
            return List.of();
        }
        LocalDateTime dayStart = date.atTime(d.getWorkStart());
        LocalDateTime dayEnd = date.atTime(d.getWorkEnd());
        List<Appointment> booked = repo.doctorOverlaps(doctorId, dayStart, dayEnd, null);
        LocalDateTime now = LocalDateTime.now(clock);
        List<AvailableSlot> slots = new ArrayList<>();
        for (LocalDateTime t = dayStart; !t.plusMinutes(d.getSlotMinutes()).isAfter(dayEnd);
             t = t.plusMinutes(d.getSlotMinutes())) {
            LocalDateTime s = t;
            LocalDateTime e = t.plusMinutes(d.getSlotMinutes());
            boolean free = booked.stream().noneMatch(a -> a.getStartTime().isBefore(e) && a.getEndTime().isAfter(s));
            if (free && s.isAfter(now)) {
                slots.add(new AvailableSlot(s, e));
            }
        }
        return slots;
    }

    @Transactional
    public Appointment book(Long patientId, Long doctorId, LocalDateTime start, Mode mode, String reason) {
        Patient patient = patients.load(patientId);
        // Lock the doctor row: concurrent bookings for this doctor run one after another.
        Doctor doctor = doctors.lockById(doctorId).filter(Doctor::isActive)
            .orElseThrow(() -> ApiException.notFound("Doctor", doctorId));
        LocalDateTime end = start.plusMinutes(doctor.getSlotMinutes());
        validateSlot(doctor, patientId, start, end, null);
        if (mode == Mode.TELEMEDICINE && !doctor.isTelemedicineEnabled()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "This doctor does not offer video visits");
        }
        Appointment a = new Appointment(patient, doctor, start, end, mode == null ? Mode.IN_PERSON : mode, reason);
        if (a.getMode() == Mode.TELEMEDICINE) {
            byte[] token = new byte[16];
            RANDOM.nextBytes(token);
            a.setTelemedicineToken(HexFormat.of().formatHex(token));
        }
        a.setNoShowRisk(noShowRisk(patientId, start).score());
        repo.save(a);
        audit.record("BOOK", "Appointment", a.getId(), "patient=" + patientId + ", doctor=" + doctorId);
        return a;
    }

    @Transactional
    public Appointment reschedule(Long id, LocalDateTime newStart) {
        Appointment a = load(id);
        if (a.getStatus() != Status.BOOKED) {
            throw ApiException.conflict("Only BOOKED appointments can move");
        }
        Doctor doctor = doctors.lockById(a.getDoctor().getId()).orElseThrow();
        LocalDateTime end = newStart.plusMinutes(doctor.getSlotMinutes());
        validateSlot(doctor, a.getPatient().getId(), newStart, end, id);
        a.reschedule(newStart, end);
        audit.record("RESCHEDULE", "Appointment", id, newStart.toString());
        return a;
    }

    @Transactional
    public Appointment changeStatus(Long id, Status next, String cancelReason) {
        Appointment a = load(id);
        if (!TRANSITIONS.get(a.getStatus()).contains(next)) {
            throw ApiException.conflict("Cannot change " + a.getStatus() + " to " + next);
        }
        if (next == Status.CANCELLED) {
            if (cancelReason == null || cancelReason.isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "A cancel reason is required");
            }
            a.setCancelReason(cancelReason);
        }
        if (next == Status.CHECKED_IN) {
            a.setCheckedInAt(LocalDateTime.now(clock));
        }
        a.setStatus(next);
        audit.record("STATUS_" + next, "Appointment", id, cancelReason);
        return a;
    }

    public Appointment load(Long id) {
        return repo.findById(id).orElseThrow(() -> ApiException.notFound("Appointment", id));
    }

    public List<Appointment> schedule(LocalDate date, Long doctorId, Status status) {
        return repo.schedule(date.atStartOfDay(), date.plusDays(1).atStartOfDay(), doctorId, status);
    }

    public List<Appointment> forPatient(Long patientId) {
        return repo.findByPatientIdOrderByStartTimeDesc(patientId);
    }

    /** The video link opens only from 15 minutes before the visit to its end. */
    public String joinVideoVisit(Long id, String token) {
        Appointment a = load(id);
        LocalDateTime now = LocalDateTime.now(clock);
        if (a.getMode() != Mode.TELEMEDICINE || a.getTelemedicineToken() == null
                || !java.security.MessageDigest.isEqual(a.getTelemedicineToken().getBytes(), token.getBytes())) {
            throw ApiException.forbidden("Invalid video-visit link");
        }
        if (now.isBefore(a.getStartTime().minusMinutes(15)) || now.isAfter(a.getEndTime())) {
            throw ApiException.conflict("The video room opens 15 minutes before the visit and closes at its end");
        }
        return "https://video.example-hospital.test/room/" + a.getId() + "-" + token.substring(0, 8);
    }

    public record NoShowRisk(int score, String band, List<String> reasons) {
    }

    /**
     * Transparent, rule-based no-show risk (administrative, not clinical). Every point has a stated reason,
     * so reception can see why a patient is flagged. Replace with a trained model when there is history data.
     */
    public NoShowRisk noShowRisk(Long patientId, LocalDateTime start) {
        int score = 10;
        List<String> reasons = new ArrayList<>();
        long noShows = repo.countByPatientIdAndStatus(patientId, Status.NO_SHOW);
        long kept = repo.countByPatientIdAndStatusIn(patientId, Set.of(Status.COMPLETED, Status.CHECKED_IN,
            Status.IN_PROGRESS));
        if (noShows > 0) {
            int pts = (int) Math.min(45, noShows * 20);
            score += pts;
            reasons.add(noShows + " earlier no-show(s): +" + pts);
        }
        if (kept == 0 && noShows == 0) {
            score += 10;
            reasons.add("first visit: +10");
        }
        long leadDays = ChronoUnit.DAYS.between(LocalDateTime.now(clock), start);
        if (leadDays > 14) {
            score += 20;
            reasons.add("booked " + leadDays + " days ahead: +20");
        } else if (leadDays > 7) {
            score += 10;
            reasons.add("booked " + leadDays + " days ahead: +10");
        }
        if (start.getDayOfWeek() == DayOfWeek.MONDAY) {
            score += 5;
            reasons.add("Monday visit: +5");
        }
        if (start.toLocalTime().isBefore(LocalTime.of(9, 0))) {
            score += 5;
            reasons.add("early-morning visit: +5");
        }
        score = Math.min(100, score);
        String band = score >= 50 ? "HIGH" : score >= 30 ? "MEDIUM" : "LOW";
        return new NoShowRisk(score, band, reasons);
    }

    /** Every 15 minutes: queue reminders for visits in the next 24 hours, only for patients who consented. */
    @Scheduled(fixedDelayString = "${hms.reminders.interval:PT15M}", initialDelayString = "PT1M")
    @Transactional
    public int sendReminders() {
        LocalDateTime now = LocalDateTime.now(clock);
        int sent = 0;
        for (Appointment a : repo.dueForReminder(now, now.plus(Duration.ofHours(24)))) {
            if (a.getPatient().isConsentToContact()) {
                notifications.notifyRole("PATIENT", "APPOINTMENT_REMINDER", a.getPatient().getId(),
                    "Reminder: visit with " + a.getDoctor().getFullName() + " at " + a.getStartTime()
                        + (a.getMode() == Mode.TELEMEDICINE ? " (video visit)" : ""));
                sent++;
            }
            a.markReminderSent();
        }
        return sent;
    }

    private void validateSlot(Doctor doctor, Long patientId, LocalDateTime start, LocalDateTime end, Long excludeId) {
        if (start.isBefore(LocalDateTime.now(clock))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The time is in the past");
        }
        if (!doctor.workingDaySet().contains(start.getDayOfWeek())
                || start.toLocalTime().isBefore(doctor.getWorkStart())
                || end.toLocalTime().isAfter(doctor.getWorkEnd()) || !end.toLocalDate().equals(start.toLocalDate())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Outside the doctor's working hours");
        }
        long minutesFromStart = Duration.between(start.toLocalDate().atTime(doctor.getWorkStart()), start).toMinutes();
        if (minutesFromStart % doctor.getSlotMinutes() != 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Start time must be on a slot boundary");
        }
        if (!repo.doctorOverlaps(doctor.getId(), start, end, excludeId).isEmpty()) {
            throw ApiException.conflict("The doctor is already booked at this time");
        }
        if (!repo.patientOverlaps(patientId, start, end, excludeId).isEmpty()) {
            throw ApiException.conflict("The patient already has an appointment at this time");
        }
    }
}
