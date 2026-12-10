package com.hms.bloodbank;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hms.bloodbank.BloodBankService.BloodUnit;
import com.hms.bloodbank.BloodBankService.Component;
import com.hms.bloodbank.BloodBankService.Donor;
import com.hms.common.BloodGroup;
import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;

@RestController
@Transactional
@RequestMapping("/api/v1/blood-bank")
@Tag(name = "Blood bank", description = "Donors, inventory, compatibility (per component), safe issue")
public class BloodBankController {

    public record DonorRequest(@NotBlank String fullName, @NotNull BloodGroup bloodGroup, String phone,
                               @NotNull @Past LocalDate dateOfBirth) {
    }

    public record DonationRequest(@NotEmpty Set<Component> components) {
    }

    public record IssueRequest(@NotNull Long patientId, @NotBlank String verifiedBy) {
    }

    public record DonorView(Long id, String fullName, String bloodGroup, String phone, LocalDate lastDonationDate,
                            boolean eligibleToday) {
        static DonorView from(Donor d) {
            return new DonorView(d.getId(), d.getFullName(), d.getBloodGroup().label(), d.getPhone(),
                d.getLastDonationDate(), d.isEligible(LocalDate.now()));
        }
    }

    private final BloodBankService service;

    BloodBankController(BloodBankService service) {
        this.service = service;
    }

    @GetMapping("/inventory")
    @PreAuthorize(Roles.ANY_STAFF)
    @Operation(summary = "Available units by component and blood group")
    public Map<String, Map<String, Long>> inventory() {
        return service.inventory();
    }

    @GetMapping("/compatibility")
    @PreAuthorize(Roles.ANY_STAFF)
    @Operation(summary = "Which donor groups a recipient can receive, for a component")
    public List<String> compatibility(@RequestParam BloodGroup recipient, @RequestParam Component component) {
        return BloodBankService.compatibleDonors(recipient, component).stream().map(BloodGroup::label).toList();
    }

    @GetMapping("/donors")
    @PreAuthorize(Roles.LAB)
    public List<DonorView> donors(@RequestParam(required = false) BloodGroup group) {
        return service.donors(group).stream().map(DonorView::from).toList();
    }

    @PostMapping("/donors")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.LAB_WRITE)
    public DonorView registerDonor(@Valid @RequestBody DonorRequest r) {
        return DonorView.from(service.registerDonor(new Donor(r.fullName(), r.bloodGroup(), r.phone(), r.dateOfBirth())));
    }

    @PostMapping("/donors/{id}/donations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.LAB_WRITE)
    @Operation(summary = "Record a donation (checks eligibility) and create units")
    public List<BloodUnit> donate(@PathVariable Long id, @Valid @RequestBody DonationRequest r) {
        return service.donate(id, r.components());
    }

    @GetMapping("/patients/{patientId}/compatible-units")
    @PreAuthorize("@patientAccess.canRead(#patientId)")
    @Operation(summary = "Compatible, unexpired units for a patient, soonest-expiring first (FEFO)")
    public List<BloodUnit> compatibleUnits(@PathVariable Long patientId, @RequestParam Component component) {
        return service.findCompatible(patientId, component);
    }

    @PostMapping("/units/{id}/issue")
    @PreAuthorize("hasAnyRole('ADMIN','LAB_TECH','NURSE','DOCTOR')")
    @Operation(summary = "Issue a unit; blocks expired/incompatible units; needs a second verifier")
    public BloodUnit issue(@PathVariable Long id, @Valid @RequestBody IssueRequest r) {
        return service.issue(id, r.patientId(), r.verifiedBy());
    }

    @PostMapping("/units/{id}/discard")
    @PreAuthorize(Roles.LAB_WRITE)
    public BloodUnit discard(@PathVariable Long id, @RequestParam String reason) {
        return service.discard(id, reason);
    }

    @GetMapping("/units/expiring")
    @PreAuthorize(Roles.LAB)
    public List<BloodUnit> expiring(@RequestParam(defaultValue = "7") int days) {
        return service.expiringWithin(Math.min(days, 60));
    }
}
