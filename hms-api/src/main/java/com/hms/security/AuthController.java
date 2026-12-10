package com.hms.security;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.common.CurrentUser;
import com.hms.config.AppProperties;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Auth & staff", description = "Sign in and manage staff accounts")
public class AuthController {

    private static final int MAX_FAILED_LOGINS = 5;
    private static final Duration LOCK_TIME = Duration.ofMinutes(15);

    public record TokenRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    public record TokenResponse(String accessToken, String tokenType, long expiresIn, Long staffId, String name,
                                String role) {
    }

    /** Password policy: 10+ characters with a letter and a digit. */
    public record CreateStaffRequest(
        @NotBlank @Size(max = 100) String fullName,
        @NotBlank @Email String email,
        @NotBlank @Size(min = 10, max = 72) @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$",
            message = "must contain a letter and a digit") String password,
        @NotNull StaffUser.Role role) {
    }

    public record StaffResponse(Long id, String fullName, String email, String role, boolean active,
                                Instant lastLoginAt) {
        static StaffResponse from(StaffUser s) {
            return new StaffResponse(s.getId(), s.getFullName(), s.getEmail(), s.getRole().name(), s.isActive(),
                s.getLastLoginAt());
        }
    }

    public record UpdateStaffRequest(StaffUser.Role role, Boolean active) {
    }

    private final StaffRepository staff;
    private final PasswordEncoder encoder;
    private final JwtEncoder jwtEncoder;
    private final AppProperties props;
    private final AuditService audit;
    private final String dummyHash;

    AuthController(StaffRepository staff, PasswordEncoder encoder, JwtEncoder jwtEncoder, AppProperties props,
                   AuditService audit) {
        this.staff = staff;
        this.encoder = encoder;
        this.jwtEncoder = jwtEncoder;
        this.props = props;
        this.audit = audit;
        this.dummyHash = encoder.encode("timing-safe-dummy-password");
    }

    @PostMapping("/auth/token")
    @Transactional(noRollbackFor = BadCredentialsException.class)
    @Operation(summary = "Sign in. Five wrong passwords lock the account for 15 minutes.")
    public TokenResponse token(@Valid @RequestBody TokenRequest req) {
        Instant now = Instant.now();
        StaffUser user = staff.findByEmailIgnoreCase(req.email().trim()).orElse(null);
        boolean ok = encoder.matches(req.password(), user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !user.isActive()) {
            audit.record("LOGIN_FAILED", "StaffUser", null, req.email());
            throw new BadCredentialsException("bad credentials");
        }
        if (user.isLocked(now)) {
            audit.record("LOGIN_LOCKED", "StaffUser", user.getId(), user.getEmail());
            throw new ApiException(HttpStatus.LOCKED, "Account is locked after too many failed sign-ins. Try later.");
        }
        if (!ok) {
            user.loginFailed(now, MAX_FAILED_LOGINS, LOCK_TIME);
            audit.record("LOGIN_FAILED", "StaffUser", user.getId(), user.getEmail());
            throw new BadCredentialsException("bad credentials");
        }
        user.loginSucceeded(now);
        audit.record("LOGIN", "StaffUser", user.getId(), user.getEmail());

        long ttl = props.jwt().ttl().toSeconds();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(props.jwt().issuer())
            .issuedAt(now)
            .expiresAt(now.plusSeconds(ttl))
            .subject(user.getEmail())
            .claim("uid", String.valueOf(user.getId()))
            .claim("name", user.getFullName())
            .claim("roles", List.of(user.getRole().name()))
            .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();
        return new TokenResponse(token, "Bearer", ttl, user.getId(), user.getFullName(), user.getRole().name());
    }

    @GetMapping("/auth/me")
    @Operation(summary = "The signed-in staff member")
    public StaffResponse me() {
        return staff.findById(CurrentUser.id()).map(StaffResponse::from)
            .orElseThrow(() -> ApiException.notFound("Staff", CurrentUser.id()));
    }

    @GetMapping("/staff")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List staff accounts (admin)")
    public List<StaffResponse> listStaff() {
        return staff.findAll().stream().map(StaffResponse::from).toList();
    }

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    @Operation(summary = "Create a staff account (admin)")
    public StaffResponse createStaff(@Valid @RequestBody CreateStaffRequest req) {
        if (staff.existsByEmailIgnoreCase(req.email())) {
            throw ApiException.conflict("Email is already used");
        }
        StaffUser s = staff.save(new StaffUser(req.fullName().trim(), req.email().trim().toLowerCase(),
            encoder.encode(req.password()), req.role()));
        audit.record("CREATE", "StaffUser", s.getId(), s.getEmail());
        return StaffResponse.from(s);
    }

    @PatchMapping("/staff/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    @Operation(summary = "Change role or deactivate a staff account (admin)")
    public StaffResponse updateStaff(@PathVariable Long id, @RequestBody UpdateStaffRequest req) {
        StaffUser s = staff.findById(id).orElseThrow(() -> ApiException.notFound("Staff", id));
        if (req.role() != null) {
            s.setRole(req.role());
        }
        if (req.active() != null) {
            s.setActive(req.active());
        }
        audit.record("UPDATE", "StaffUser", id, "role=" + s.getRole() + ", active=" + s.isActive());
        return StaffResponse.from(s);
    }
}
