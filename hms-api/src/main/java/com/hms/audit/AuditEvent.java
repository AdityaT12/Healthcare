package com.hms.audit;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/**
 * Append-only access log. HIPAA's audit-control safeguard expects a record of
 * who viewed or changed protected health information, and when.
 */
@Entity
@Table(name = "audit_event", indexes = {
    @Index(name = "idx_audit_resource", columnList = "resourceType,resourceId"),
    @Index(name = "idx_audit_at", columnList = "at")})
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Instant at;

    @Column(nullable = false, length = 254)
    private String actor;

    @Column(nullable = false, length = 40)
    private String action;

    @Column(nullable = false, length = 60)
    private String resourceType;

    private Long resourceId;

    @Column(length = 500)
    private String details;

    @Column(length = 64)
    private String clientIp;

    /** Hash of the previous event. Changing or deleting any row breaks the chain (tamper evidence). */
    @Column(nullable = false, length = 64)
    private String prevHash;

    @Column(nullable = false, length = 64)
    private String hash;

    protected AuditEvent() {
    }

    public AuditEvent(String actor, String action, String resourceType, Long resourceId, String details,
                      String clientIp) {
        this.at = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        this.actor = actor;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.details = details == null ? null : details.substring(0, Math.min(500, details.length()));
        this.clientIp = clientIp;
    }

    /** Canonical text that the hash covers. */
    String canonical() {
        return String.join("|", String.valueOf(at.toEpochMilli()), actor, action, resourceType,
            String.valueOf(resourceId), String.valueOf(details), String.valueOf(clientIp), prevHash);
    }

    void chain(String prevHash, java.util.function.UnaryOperator<String> sha256) {
        this.prevHash = prevHash;
        this.hash = sha256.apply(canonical());
    }

    public Long getId() { return id; }
    public Instant getAt() { return at; }
    public String getActor() { return actor; }
    public String getAction() { return action; }
    public String getResourceType() { return resourceType; }
    public Long getResourceId() { return resourceId; }
    public String getDetails() { return details; }
    public String getClientIp() { return clientIp; }
    public String getPrevHash() { return prevHash; }
    public String getHash() { return hash; }
}
