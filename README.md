# Healthcare — Hospital Management System

This repository holds two versions of a hospital management system:

| Folder | What it is | Status |
|--------|-----------|--------|
| [`hms-api/`](hms-api/README.md) | Modern Spring Boot 4 / Java 21 REST API with a web console, clinical safety rules, security controls, and FHIR R4 | **Active** |
| [`HospitalDesign/`](HospitalDesign) | Original JSP / Servlet / JDBC application (about 2015) with MySQL schema `fullandfinal.sql` | Legacy, kept for reference |

![HMS console](docs/hms-console.png)

> Synthetic data only. Not validated for clinical use. Read [SAFETY.md](SAFETY.md).

## Highlights of hms-api

- **Patient safety**: NEWS2 early warning score from vital signs; drug-allergy and drug-drug interaction checks that block until a doctor gives an override reason; lab critical values that must be acknowledged; blood compatibility per component; FEFO stock that never uses expired items.
- **Security and privacy**: role-based access plus patient-level (care-team) access; break-the-glass emergency access with review; tamper-evident (hash-chained) audit of reads and writes; AES-256-GCM encryption of sensitive fields; account lockout; short tokens; rate limits; security headers.
- **Hospital workflows**: appointments with conflict-free slot booking and video visits; admit / transfer / discharge with a bed board; lab orders; blood bank; pharmacy; billing with an insurance split; ambulance dispatch; triage; dashboard; notifications.
- **Interoperability**: HL7 FHIR R4 read API (Patient, Practitioner, Appointment, Observation, AllergyIntolerance, MedicationRequest).
- **Engineering**: Spring Boot 4.1, Flyway, OpenAPI, 73 automated tests, Docker, GitHub Actions CI.

## Quick start

1. Install Java 21.
2. Run the API:
   ```bash
   cd hms-api
   ./mvnw spring-boot:run
   ```
3. Open <http://localhost:8080/> and sign in as `admin@hms.local` with password `Demo@12345`.

See [hms-api/README.md](hms-api/README.md) for all features, settings, and Docker steps.

## Legacy application (HospitalDesign)

The legacy app is a Dynamic Web Project for Apache Tomcat and MySQL.

1. Create the database: run `fullandfinal.sql` in MySQL (it creates the `hmt` schema).
2. Set the database settings as environment variables (or `-D` system properties) for Tomcat:

   | Variable | Default |
   |----------|---------|
   | `HMS_DB_URL` | `jdbc:mysql://localhost:3306/hmt` |
   | `HMS_DB_USER` | `root` |
   | `HMS_DB_PASSWORD` | (none; you must set it) |

3. Deploy `HospitalDesign` to Tomcat.

Credentials are no longer in the source code. The legacy app still has other known weaknesses (SQL built by string concatenation, plain-text passwords in `login_control`). Use `hms-api` for anything new.

## License

[MIT](LICENSE) © 2026 Aditya Tripathi
