package com.hms.ambulance;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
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

import com.hms.audit.AuditService;
import com.hms.common.ApiException;
import com.hms.common.Auditable;
import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Ambulance fleet and dispatch, with priority-based vehicle selection and response-time tracking. */
@RestController
@Transactional
@RequestMapping("/api/v1/ambulances")
@Tag(name = "Ambulance", description = "Fleet status and emergency dispatch")
public class AmbulanceController {

    public enum Type { BLS, ALS } // basic / advanced life support

    public enum Status { AVAILABLE, DISPATCHED, MAINTENANCE }

    public enum Priority { CRITICAL, URGENT, ROUTINE }

    @Entity(name = "Ambulance")
    @Table(name = "ambulance")
    public static class Ambulance extends Auditable {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false, unique = true, length = 20) private String vehicleNumber;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 5) private Type type;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private Status status = Status.AVAILABLE;
        @Column(nullable = false, length = 100) private String driverName;
        @Column(nullable = false, length = 20) private String driverPhone;
        protected Ambulance() { }
        public Ambulance(String vehicleNumber, Type type, String driverName, String driverPhone) {
            this.vehicleNumber = vehicleNumber; this.type = type; this.driverName = driverName; this.driverPhone = driverPhone;
        }
        public Long getId() { return id; }
        public String getVehicleNumber() { return vehicleNumber; }
        public Type getType() { return type; }
        public Status getStatus() { return status; }
        public String getDriverName() { return driverName; }
        public String getDriverPhone() { return driverPhone; }
    }

    @Entity(name = "Dispatch")
    @Table(name = "ambulance_dispatch")
    public static class Dispatch {
        public enum State { EN_ROUTE, ARRIVED_SCENE, COMPLETED, CANCELLED }
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
        @Column(nullable = false) private Long ambulanceId;
        @Column(nullable = false, length = 20) private String vehicleNumber;
        @Column(nullable = false, length = 300) private String pickupAddress;
        @Column(nullable = false, length = 20) private String callerPhone;
        @Column(length = 300) private String complaint;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private Priority priority;
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private State state = State.EN_ROUTE;
        @Column(nullable = false) private Instant dispatchedAt = Instant.now();
        private Instant arrivedAt;
        private Instant completedAt;
        protected Dispatch() { }
        public Long getId() { return id; }
        public Long getAmbulanceId() { return ambulanceId; }
        public String getVehicleNumber() { return vehicleNumber; }
        public String getPickupAddress() { return pickupAddress; }
        public String getCallerPhone() { return callerPhone; }
        public String getComplaint() { return complaint; }
        public Priority getPriority() { return priority; }
        public State getState() { return state; }
        public Instant getDispatchedAt() { return dispatchedAt; }
        public Instant getArrivedAt() { return arrivedAt; }
        public Instant getCompletedAt() { return completedAt; }
        /** Minutes from dispatch to arrival at the scene. */
        public Long getResponseMinutes() {
            return arrivedAt == null ? null : Duration.between(dispatchedAt, arrivedAt).toMinutes();
        }
    }

    public interface AmbulanceRepository extends JpaRepository<Ambulance, Long> {
        List<Ambulance> findByStatus(Status status);
    }

    public interface DispatchRepository extends JpaRepository<Dispatch, Long> {
        List<Dispatch> findTop50ByOrderByDispatchedAtDesc();
    }

    public record AmbulanceRequest(@NotBlank String vehicleNumber, @NotNull Type type, @NotBlank String driverName,
                                   @NotBlank String driverPhone) {
    }

    public record DispatchRequest(@NotBlank String pickupAddress, @NotBlank String callerPhone, String complaint,
                                  @NotNull Priority priority) {
    }

    private final AmbulanceRepository fleet;
    private final DispatchRepository dispatches;
    private final AuditService audit;

    AmbulanceController(AmbulanceRepository fleet, DispatchRepository dispatches, AuditService audit) {
        this.fleet = fleet;
        this.dispatches = dispatches;
        this.audit = audit;
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_STAFF)
    public List<Ambulance> fleet() {
        return fleet.findAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.ADMIN)
    public Ambulance add(@Valid @RequestBody AmbulanceRequest r) {
        return fleet.save(new Ambulance(r.vehicleNumber(), r.type(), r.driverName(), r.driverPhone()));
    }

    @PostMapping("/dispatch")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Dispatch: CRITICAL calls prefer an ALS (advanced life support) vehicle")
    public Dispatch dispatch(@Valid @RequestBody DispatchRequest r) {
        Comparator<Ambulance> preference = Comparator.comparing(
            a -> r.priority() == Priority.CRITICAL ? (a.type == Type.ALS ? 0 : 1) : (a.type == Type.BLS ? 0 : 1));
        Ambulance a = fleet.findByStatus(Status.AVAILABLE).stream().min(preference)
            .orElseThrow(() -> ApiException.conflict("No ambulance is available. Escalate to the city emergency service."));
        a.status = Status.DISPATCHED;
        Dispatch d = new Dispatch();
        d.ambulanceId = a.getId();
        d.vehicleNumber = a.getVehicleNumber();
        d.pickupAddress = r.pickupAddress();
        d.callerPhone = r.callerPhone();
        d.complaint = r.complaint();
        d.priority = r.priority();
        dispatches.save(d);
        audit.record("DISPATCH", "Ambulance", a.getId(), r.priority() + " to " + r.pickupAddress());
        return d;
    }

    @PostMapping("/dispatches/{id}/state")
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Update a run: ARRIVED_SCENE, COMPLETED or CANCELLED (frees the vehicle)")
    public Dispatch updateState(@PathVariable Long id, @RequestParam Dispatch.State state) {
        Dispatch d = dispatches.findById(id).orElseThrow(() -> ApiException.notFound("Dispatch", id));
        if (d.state == Dispatch.State.COMPLETED || d.state == Dispatch.State.CANCELLED) {
            throw ApiException.conflict("Run already closed");
        }
        d.state = state;
        if (state == Dispatch.State.ARRIVED_SCENE) {
            d.arrivedAt = Instant.now();
        }
        if (state == Dispatch.State.COMPLETED || state == Dispatch.State.CANCELLED) {
            d.completedAt = Instant.now();
            fleet.findById(d.ambulanceId).ifPresent(a -> a.status = Status.AVAILABLE);
        }
        return d;
    }

    @GetMapping("/dispatches")
    @PreAuthorize(Roles.FRONT_DESK)
    public List<Dispatch> recent() {
        return dispatches.findTop50ByOrderByDispatchedAtDesc();
    }
}
