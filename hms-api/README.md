# hms-api — Hospital Management System API

A modern Spring Boot rebuild of the legacy JSP hospital system in this repository.
It covers the same hospital areas and adds clinical safety rules, security controls, and FHIR R4 interoperability.

![HMS console](../docs/hms-console.png)

> Synthetic data only. Not validated for clinical use. Read [SAFETY.md](../SAFETY.md).

## Technology

| Item | Version / tool |
|------|----------------|
| Java | 21 (virtual threads on) |
| Framework | Spring Boot 4.1, Spring Framework 7, Spring Security 7 |
| Persistence | Spring Data JPA (Hibernate 7), Flyway (H2 and MySQL scripts) |
| Security | Stateless JWT (JSON Web Token), Spring's Nimbus resource server, BCrypt |
| API docs | OpenAPI 3 with springdoc 3.2 (Swagger UI) |
| Ops | Actuator health probes, Prometheus metrics, optional ECS JSON logs, Docker, GitHub Actions |

No third-party libraries outside the Spring ecosystem, H2, MySQL Connector/J, and Flyway.

## Modules

| Module | Main features |
|--------|---------------|
| Staff and auth | Seven roles (ADMIN, DOCTOR, NURSE, RECEPTIONIST, LAB_TECH, PHARMACIST, BILLING), password policy, lockout after 5 failed sign-ins, 15-minute tokens |
| Patients | Registration with MRN (medical record number), duplicate warning, allergies, insurance, consent flags, restricted (VIP) records, soft deactivation |
| Access control | Doctors see a chart only when on the patient's care team. Break-the-glass gives 60-minute emergency access with a reason and password re-entry. Admins review every use. |
| Audit | Append-only log of reads and writes. Each row holds the SHA-256 hash of the previous row. `GET /api/v1/audit/verify` finds tampering. |
| Encryption | Address, chronic conditions, and insurance policy number are AES-256-GCM encrypted in the database |
| Doctors | Directory and weekly schedule templates |
| Appointments | Free-slot search, booking with doctor and patient conflict checks (row lock), state machine (BOOKED → CHECKED_IN → IN_PROGRESS → COMPLETED, or CANCELLED / NO_SHOW), rescheduling, video-visit links valid only in the visit window, explainable no-show risk, reminders only for patients who consented |
| Wards (ADT) | Bed board, admit, transfer, discharge with summary, bed state machine (AVAILABLE → OCCUPIED → CLEANING → AVAILABLE), ADT event history, occupancy per ward |
| Clinical | Vital signs with NEWS2 score and breakdown, alerts to nurses and doctors. Prescriptions with drug-allergy (by drug class) and drug-drug interaction checks. High-severity warnings block until the doctor gives an override reason, which is audited. |
| Laboratory | LOINC-coded test catalog, orders, specimen barcode, results flagged N / L / H / LL / HH, critical-value alerts, acknowledgement, and escalation after 30 minutes |
| Blood bank | Donors with eligibility (age 18–65, 56 days between donations), units per component, compatibility rules per component (red cells, plasma, platelets), FEFO selection, expiry blocking, two-person check on issue, daily expiry job |
| Pharmacy | Stock by batch, FEFO dispensing that never uses expired stock, controlled-substance audit, low-stock and expiry alerts |
| Billing | Invoices with tax, discount, and insurance/patient split (BigDecimal, HALF_UP), invoice from an admission (room days, doctor visits, lab tests), payments, void |
| Ambulance | Fleet status, dispatch (CRITICAL calls prefer an advanced-life-support vehicle), response time |
| Triage | Rule-based urgency and department suggestion with the rules shown |
| Notifications | Role-based staff alerts and a patient reminder outbox |
| Dashboard | One call for census, appointments, beds, lab, NEWS2, stock, blood, and revenue |
| FHIR R4 | `CapabilityStatement`, `Patient`, `Practitioner`, `Appointment`, `Observation` (vital signs and laboratory), `AllergyIntolerance`, `MedicationRequest` |
| Web console | A small built-in page at `/` with KPIs, bed board, alerts, patient search, and blood stock |

## Run locally

1. Install Java 21.
2. Start the API from the `hms-api` folder:
   ```bash
   ./mvnw spring-boot:run
   ```
3. Open the console: <http://localhost:8080/>
4. Open the API docs: <http://localhost:8080/swagger-ui.html>

The default profile uses an in-memory H2 database and loads synthetic demo data.

| Login | Role |
|-------|------|
| `admin@hms.local` | ADMIN |
| `doctor@hms.local`, `doctor2@hms.local` | DOCTOR |
| `nurse@hms.local` | NURSE |
| `reception@hms.local` | RECEPTIONIST |
| `lab@hms.local`, `lab2@hms.local` | LAB_TECH |
| `pharmacy@hms.local` | PHARMACIST |
| `billing@hms.local` | BILLING |

All demo logins use the password in `HMS_ADMIN_PASSWORD`. The local default is `Demo@12345`.

## Try the safety rules

1. Get a token:
   ```bash
   TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/token -H 'Content-Type: application/json' \
     -d '{"email":"reception@hms.local","password":"Demo@12345"}' | jq -r .accessToken)
   ```
2. Book patient 1 with doctor 1 (this puts the doctor on the care team):
   ```bash
   curl -X POST localhost:8080/api/v1/appointments -H "Authorization: Bearer $TOKEN" \
     -H 'Content-Type: application/json' -d '{"patientId":1,"doctorId":1,"start":"2030-01-07T10:00:00"}'
   ```
3. Sign in as `doctor@hms.local` and prescribe amoxicillin to patient 1, who is allergic to penicillin.
   The API returns `422` with the warning. Send `overrideReason` to continue; the override is audited.

## Configuration

Set these variables in every real environment. Do not commit real values.

| Variable | Purpose |
|----------|---------|
| `HMS_DB_URL`, `HMS_DB_USER`, `HMS_DB_PASSWORD` | Database connection (MySQL in production) |
| `HMS_JWT_SECRET` | JWT signing key, minimum 32 characters |
| `HMS_ENCRYPTION_KEY` | PHI encryption key: 32 bytes, base64 (`openssl rand -base64 32`) |
| `HMS_ADMIN_PASSWORD` | Password of the seeded demo accounts |
| `HMS_SEED_DATA` | `false` to stop demo data loading |
| `HMS_TOKEN_TTL` | Access token lifetime (default `15m`) |
| `HMS_TAX_RATE`, `HMS_CURRENCY` | Billing settings (default `0.05`, `INR`) |
| `HMS_LOG_FORMAT` | `ecs` for JSON logs |

## Run with Docker and MySQL

1. Make a `.env` file next to `compose.yaml`. Set `HMS_DB_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `HMS_JWT_SECRET`, `HMS_ENCRYPTION_KEY`, and `HMS_ADMIN_PASSWORD`.
2. Start the stack:
   ```bash
   docker compose up --build
   ```

Flyway picks the schema script for the database: `db/migration/h2` or `db/migration/mysql`.
The MySQL script is generated from the entities with Hibernate's MySQL dialect. All 73 tests also pass on MySQL 8.0:

```bash
HMS_DB_URL=jdbc:mysql://localhost:3306/hms HMS_DB_USER=hms HMS_DB_PASSWORD=... ./mvnw verify
```

## Test

```bash
./mvnw verify
```

73 tests cover:

- NEWS2 boundary values for every parameter
- blood compatibility per component
- billing arithmetic
- drug-allergy and interaction rules
- end-to-end rules: object-level access, break-the-glass, double-booking, prescription blocking, PHI encryption at rest, audit chain, incompatible blood, account lockout

## Project layout

```
src/main/java/com/hms
├── security      staff, JWT, PHI encryption
├── audit         hash-chained audit log
├── patient       patients, access policy, break-the-glass
├── doctor, appointment, ward, clinical, lab, bloodbank, pharmacy, billing, ambulance
├── notification, dashboard, triage
├── fhir          FHIR R4 facade
└── config        settings, OpenAPI, rate limit, demo data
```
