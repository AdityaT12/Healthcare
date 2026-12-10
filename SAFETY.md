# Safety and compliance notes

Read this before you use any part of this project with real patients.

## Status

- This project is a **portfolio and learning project**. It is **not validated for clinical use**.
- Use **synthetic data only**. The demo data in `DataSeeder` is invented. Do not load real patient records.
- The project is not certified for HIPAA, ABDM, or any other regulation. The controls below show the design intent only.

## Clinical decision support limits

| Feature | Limit |
|---------|-------|
| Drug-allergy and drug-drug interaction checks | The rule table in `MedicationSafety` is **illustrative and not comprehensive**. NLM stopped its free interaction API on 2 January 2024. For real use, connect a licensed knowledge base through the `InteractionSource` interface. |
| NEWS2 early warning score | Follows the Royal College of Physicians NEWS2 chart (2017). A clinician must set SpO2 Scale 2; the system never infers it. The score supports clinical judgement; it does not replace it. |
| Lab reference and critical ranges | The seeded ranges are adult examples. Each laboratory must set its own ranges. |
| Blood component shelf life and compatibility | Shelf lives are typical values. Local blood-bank procedures govern. Emergency uncrossmatched release is not modelled. |
| Triage | Rule-based **navigation, not diagnosis**. Every result lists the rules that fired. Staff make the decision. |
| No-show risk | Administrative estimate from transparent rules. It is not a clinical prediction. |

## Security controls (design intent)

| Control | Where |
|---------|-------|
| Object-level authorization (doctors see only their care-team patients) | `PatientAccessPolicy` |
| Emergency (break-the-glass) access: reason, password re-entry, 60-minute limit, admin review | `PatientAccessPolicy.BreakGlassController` |
| Tamper-evident audit log of reads and writes (SHA-256 hash chain) | `AuditService` |
| PHI field encryption at rest (AES-256-GCM, key version prefix) | `PhiEncryptor` |
| Short access tokens (15 minutes) as automatic logoff | `hms.jwt.ttl` |
| Account lockout after 5 failed sign-ins | `AuthController` |
| Rate limiting, security headers (CSP, HSTS, frame deny) | `RateLimitFilter`, `SecurityConfig` |

## Known gaps before production

1. Add multi-factor authentication (Spring Security 7 has native MFA support).
2. Add refresh-token rotation and a server-side token revocation list.
3. Load keys and secrets from a vault or KMS, and plan key rotation.
4. Add blind indexes if you must search encrypted fields.
5. Run the audit hash chain with a database lock when you run more than one instance.
6. Replace the hand-built FHIR facade with HAPI FHIR 9 for full conformance, and validate it with the HL7 FHIR validator.
7. Do a security review and a penetration test.
