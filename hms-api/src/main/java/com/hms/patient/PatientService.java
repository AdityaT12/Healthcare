package com.hms.patient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.common.BloodGroup;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Service
@Transactional(readOnly = true)
public class PatientService {

    public interface PatientRepository extends JpaRepository<Patient, Long> {

        @Query("""
            select p from Patient p
            where p.active = true
              and (:q is null
                   or lower(concat(p.firstName, ' ', p.lastName)) like lower(concat('%', :q, '%'))
                   or p.mrn = upper(:q)
                   or p.phone like concat('%', :q, '%'))""")
        Page<Patient> search(@Param("q") String q, Pageable pageable);

        List<Patient> findByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndDateOfBirth(String first, String last,
                                                                                    LocalDate dob);

        long countByActiveTrue();
    }

    public record PatientRequest(
        @NotBlank @Size(max = 60) String firstName,
        @NotBlank @Size(max = 60) String lastName,
        @NotNull @Past LocalDate dateOfBirth,
        Patient.Gender gender,
        @Pattern(regexp = "^[+0-9 ()-]{7,20}$", message = "must be a valid phone number") String phone,
        @Email String email,
        @Size(max = 300) String address,
        BloodGroup bloodGroup,
        @Size(max = 500) String allergies,
        @Size(max = 500) String chronicConditions,
        @Size(max = 100) String emergencyContactName,
        @Pattern(regexp = "^[+0-9 ()-]{7,20}$", message = "must be a valid phone number") String emergencyContactPhone,
        @Size(max = 100) String insuranceProvider,
        @Size(max = 60) String insurancePolicyNumber,
        @DecimalMin("0.00") @DecimalMax("1.00") BigDecimal insuranceCoverage,
        boolean consentToContact,
        boolean consentToShare,
        boolean restricted) {
    }

    public record PatientResponse(Long id, String mrn, String firstName, String lastName, LocalDate dateOfBirth,
                                  int age, String gender, String phone, String email, String address,
                                  String bloodGroup, String allergies, String chronicConditions,
                                  String emergencyContactName, String emergencyContactPhone,
                                  String insuranceProvider, String insurancePolicyNumber,
                                  BigDecimal insuranceCoverage, boolean consentToContact, boolean consentToShare,
                                  boolean restricted, java.time.Instant createdAt) {

        public static PatientResponse from(Patient p) {
            return new PatientResponse(p.getId(), p.getMrn(), p.getFirstName(), p.getLastName(), p.getDateOfBirth(),
                p.age(), p.getGender().name(), p.getPhone(), p.getEmail(), p.getAddress(),
                p.getBloodGroup() == null ? null : p.getBloodGroup().label(), p.getAllergies(),
                p.getChronicConditions(), p.getEmergencyContactName(), p.getEmergencyContactPhone(),
                p.getInsuranceProvider(), p.getInsurancePolicyNumber(), p.getInsuranceCoverage(),
                p.isConsentToContact(), p.isConsentToShare(), p.isRestricted(), p.getCreatedAt());
        }
    }

    /** Small list view: shows only what a search result needs (minimum necessary). */
    public record PatientSummary(Long id, String mrn, String name, int age, String gender, String phone) {
        static PatientSummary from(Patient p) {
            return new PatientSummary(p.getId(), p.getMrn(), p.fullName(), p.age(), p.getGender().name(), p.getPhone());
        }
    }

    private final PatientRepository repo;
    private final AuditService audit;

    PatientService(PatientRepository repo, AuditService audit) {
        this.repo = repo;
        this.audit = audit;
    }

    public Page<PatientSummary> search(String q, Pageable pageable) {
        String text = (q == null || q.isBlank()) ? null : q.trim();
        audit.record("SEARCH", "Patient", null, "q=" + (text == null ? "" : text));
        return repo.search(text, pageable).map(PatientSummary::from);
    }

    public PatientResponse get(Long id) {
        Patient p = load(id);
        audit.record("READ", "Patient", id, null);
        return PatientResponse.from(p);
    }

    /** Loads a patient for other modules, without an audit entry of its own. */
    public Patient load(Long id) {
        return repo.findById(id).filter(Patient::isActive).orElseThrow(() -> ApiException.notFound("Patient", id));
    }

    /**
     * Registers a patient. A possible duplicate (same name and birth date) returns 409
     * unless allowDuplicate is true, which prevents split medical records.
     */
    @Transactional
    public PatientResponse create(PatientRequest req, boolean allowDuplicate) {
        if (!allowDuplicate && !repo.findByFirstNameIgnoreCaseAndLastNameIgnoreCaseAndDateOfBirth(
                req.firstName().trim(), req.lastName().trim(), req.dateOfBirth()).isEmpty()) {
            throw ApiException.conflict("A patient with this name and date of birth exists. "
                + "Search first, or send allowDuplicate=true.");
        }
        Patient p = new Patient(req.firstName().trim(), req.lastName().trim(), req.dateOfBirth(),
            req.gender() == null ? Patient.Gender.UNKNOWN : req.gender());
        apply(p, req);
        repo.saveAndFlush(p);
        p.assignMrn();
        audit.record("CREATE", "Patient", p.getId(), p.getMrn());
        return PatientResponse.from(p);
    }

    @Transactional
    public PatientResponse update(Long id, PatientRequest req) {
        Patient p = load(id);
        p.setFirstName(req.firstName().trim());
        p.setLastName(req.lastName().trim());
        p.setDateOfBirth(req.dateOfBirth());
        if (req.gender() != null) {
            p.setGender(req.gender());
        }
        apply(p, req);
        audit.record("UPDATE", "Patient", id, null);
        return PatientResponse.from(p);
    }

    /** Records are deactivated, never physically deleted (medical record retention). */
    @Transactional
    public void deactivate(Long id) {
        load(id).setActive(false);
        audit.record("DEACTIVATE", "Patient", id, null);
    }

    public long countActive() {
        return repo.countByActiveTrue();
    }

    private static void apply(Patient p, PatientRequest r) {
        p.setPhone(r.phone());
        p.setEmail(r.email());
        p.setAddress(r.address());
        p.setBloodGroup(r.bloodGroup());
        p.setAllergies(r.allergies());
        p.setChronicConditions(r.chronicConditions());
        p.setEmergencyContactName(r.emergencyContactName());
        p.setEmergencyContactPhone(r.emergencyContactPhone());
        p.setInsuranceProvider(r.insuranceProvider());
        p.setInsurancePolicyNumber(r.insurancePolicyNumber());
        p.setInsuranceCoverage(r.insuranceCoverage());
        p.setConsentToContact(r.consentToContact());
        p.setConsentToShare(r.consentToShare());
        p.setRestricted(r.restricted());
    }
}
