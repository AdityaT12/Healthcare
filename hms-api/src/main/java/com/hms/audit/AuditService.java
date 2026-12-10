package com.hms.audit;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.hms.common.ApiException;
import com.hms.common.CurrentUser;
import com.hms.common.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Service
public class AuditService {

    public interface AuditRepository extends JpaRepository<AuditEvent, Long> {

        @Query("""
            select e from AuditEvent e
            where (:type is null or e.resourceType = :type)
              and (:id is null or e.resourceId = :id)
              and (:actor is null or e.actor = :actor)
            order by e.at desc""")
        Page<AuditEvent> search(@Param("type") String type, @Param("id") Long id, @Param("actor") String actor,
                                Pageable pageable);

        List<AuditEvent> findTop10ByActionOrderByAtDesc(String action);

        java.util.Optional<AuditEvent> findTopByOrderByIdDesc();

        List<AuditEvent> findAllByOrderByIdAsc();

        long countByActionAndAtAfter(String action, Instant after);
    }

    private final AuditRepository repo;
    private final org.springframework.transaction.support.TransactionTemplate newTx;
    private final java.util.concurrent.locks.ReentrantLock chainLock = new java.util.concurrent.locks.ReentrantLock();

    AuditService(AuditRepository repo, org.springframework.transaction.PlatformTransactionManager txManager) {
        this.repo = repo;
        this.newTx = new org.springframework.transaction.support.TransactionTemplate(txManager);
        this.newTx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Writes one event in its own transaction, so failed actions (for example a failed login) are still logged.
     * The lock is held until commit, so two events never link to the same previous hash.
     * (For several app instances, use a database lock instead.)
     */
    public void record(String action, String resourceType, Long resourceId, String details) {
        AuditEvent event = new AuditEvent(CurrentUser.username(), action, resourceType, resourceId, details, clientIp());
        chainLock.lock();
        try {
            newTx.executeWithoutResult(status -> {
                String prev = repo.findTopByOrderByIdDesc().map(AuditEvent::getHash).orElse(GENESIS);
                event.chain(prev, AuditService::sha256);
                repo.save(event);
            });
        } finally {
            chainLock.unlock();
        }
    }

    public record ChainCheck(boolean valid, long eventsChecked, Long firstBrokenEventId) {
    }

    /** Recomputes every hash. A changed, inserted or deleted row makes the chain invalid. */
    @Transactional(readOnly = true)
    public ChainCheck verifyChain() {
        String prev = GENESIS;
        long n = 0;
        for (AuditEvent e : repo.findAllByOrderByIdAsc()) {
            n++;
            if (!e.getPrevHash().equals(prev) || !sha256(e.canonical()).equals(e.getHash())) {
                return new ChainCheck(false, n, e.getId());
            }
            prev = e.getHash();
        }
        return new ChainCheck(true, n, null);
    }

    private static final String GENESIS = "0".repeat(64);

    static String sha256(String text) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public Page<AuditEvent> search(String type, Long id, String actor, Pageable pageable) {
        return repo.search(type, id, actor, pageable);
    }

    private static String clientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest().getRemoteAddr();
        }
        return null;
    }

    @RestController
    @RequestMapping("/api/v1/audit")
    @Tag(name = "Audit log", description = "Who accessed which record (admin only)")
    static class AuditController {

        private final AuditService service;

        AuditController(AuditService service) {
            this.service = service;
        }

        @GetMapping
        @PreAuthorize("hasRole('ADMIN')")
        @Operation(summary = "Search the audit log. Example: resourceType=Patient&resourceId=1")
        PageResponse<AuditEvent> search(@RequestParam(required = false) String resourceType,
                                        @RequestParam(required = false) Long resourceId,
                                        @RequestParam(required = false) String actor,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "50") int size) {
            if (size > 200) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "size must be 200 or less");
            }
            return PageResponse.of(service.search(resourceType, resourceId, actor,
                org.springframework.data.domain.PageRequest.of(page, size)), e -> e);
        }

        @GetMapping("/verify")
        @PreAuthorize("hasRole('ADMIN')")
        @Operation(summary = "Check the hash chain for tampering")
        ChainCheck verify() {
            return service.verifyChain();
        }
    }
}
