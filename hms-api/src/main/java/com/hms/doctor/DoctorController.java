package com.hms.doctor;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hms.common.ApiException;
import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.LockModeType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/v1/doctors")
@Tag(name = "Doctors", description = "Doctor directory and weekly schedules")
public class DoctorController {

    public interface DoctorRepository extends JpaRepository<Doctor, Long> {

        @Query("""
            select d from Doctor d where d.active = true
              and (:q is null or lower(d.fullName) like lower(concat('%', :q, '%'))
                   or lower(d.specialization) like lower(concat('%', :q, '%'))
                   or lower(d.department) like lower(concat('%', :q, '%')))
            order by d.fullName""")
        List<Doctor> search(@Param("q") String q);

        /** Row lock that serializes bookings for one doctor, so two clerks cannot take the same slot. */
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select d from Doctor d where d.id = :id")
        Optional<Doctor> lockById(@Param("id") Long id);

        List<Doctor> findByDepartmentIgnoreCaseAndActiveTrue(String department);

        Optional<Doctor> findByStaffUserId(Long staffUserId);
    }

    public record DoctorRequest(@NotBlank String fullName, @NotBlank String specialization,
                                @NotBlank String department, String licenseNumber, String phone,
                                @NotNull @DecimalMin("0.00") BigDecimal consultationFee,
                                @NotNull LocalTime workStart, @NotNull LocalTime workEnd,
                                @Min(5) @Max(240) int slotMinutes, @NotEmpty Set<DayOfWeek> workingDays,
                                boolean telemedicineEnabled, Long staffUserId) {
    }

    public record DoctorResponse(Long id, String fullName, String specialization, String department,
                                 String licenseNumber, BigDecimal consultationFee, LocalTime workStart,
                                 LocalTime workEnd, int slotMinutes, Set<DayOfWeek> workingDays,
                                 boolean telemedicineEnabled) {
        public static DoctorResponse from(Doctor d) {
            return new DoctorResponse(d.getId(), d.getFullName(), d.getSpecialization(), d.getDepartment(),
                d.getLicenseNumber(), d.getConsultationFee(), d.getWorkStart(), d.getWorkEnd(), d.getSlotMinutes(),
                d.workingDaySet(), d.isTelemedicineEnabled());
        }
    }

    private final DoctorRepository repo;

    DoctorController(DoctorRepository repo) {
        this.repo = repo;
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_STAFF)
    @Operation(summary = "Find doctors by name, specialization or department")
    public List<DoctorResponse> search(@RequestParam(required = false) String q) {
        return repo.search(q == null || q.isBlank() ? null : q.trim()).stream().map(DoctorResponse::from).toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize(Roles.ANY_STAFF)
    public DoctorResponse get(@PathVariable Long id) {
        return DoctorResponse.from(repo.findById(id).orElseThrow(() -> ApiException.notFound("Doctor", id)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.ADMIN)
    @Transactional
    @Operation(summary = "Add a doctor and schedule template (admin)")
    public DoctorResponse create(@Valid @RequestBody DoctorRequest req) {
        Doctor d = new Doctor(req.fullName(), req.specialization(), req.department(), req.consultationFee(),
            req.workStart(), req.workEnd(), req.slotMinutes(), req.workingDays());
        apply(d, req);
        return DoctorResponse.from(repo.save(d));
    }

    @PutMapping("/{id}")
    @PreAuthorize(Roles.ADMIN)
    @Transactional
    @Operation(summary = "Update a doctor and schedule template (admin)")
    public DoctorResponse update(@PathVariable Long id, @Valid @RequestBody DoctorRequest req) {
        Doctor d = repo.findById(id).orElseThrow(() -> ApiException.notFound("Doctor", id));
        d.setFullName(req.fullName());
        d.setSpecialization(req.specialization());
        d.setDepartment(req.department());
        d.setConsultationFee(req.consultationFee());
        d.setWorkStart(req.workStart());
        d.setWorkEnd(req.workEnd());
        d.setSlotMinutes(req.slotMinutes());
        d.setWorkingDays(req.workingDays());
        apply(d, req);
        return DoctorResponse.from(d);
    }

    private static void apply(Doctor d, DoctorRequest req) {
        if (!req.workEnd().isAfter(req.workStart())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "workEnd must be after workStart");
        }
        d.setLicenseNumber(req.licenseNumber());
        d.setPhone(req.phone());
        d.setTelemedicineEnabled(req.telemedicineEnabled());
        d.setStaffUserId(req.staffUserId());
    }
}
