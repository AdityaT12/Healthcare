package com.hms.fhir;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.hms.appointment.Appointment;
import com.hms.appointment.AppointmentService;
import com.hms.audit.AuditService;
import com.hms.clinical.ClinicalService;
import com.hms.clinical.ClinicalService.VitalSigns;
import com.hms.common.ApiException;
import com.hms.common.Roles;
import com.hms.doctor.Doctor;
import com.hms.doctor.DoctorController.DoctorRepository;
import com.hms.lab.LabService;
import com.hms.lab.LabService.LabOrder;
import com.hms.patient.Patient;
import com.hms.patient.PatientService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * A small HL7 FHIR R4 (4.0.1) read-only facade over the HMS data, shaped after US Core.
 * Hand-built JSON keeps the module free of extra dependencies. For full conformance
 * (validation, _include, paging, every search parameter) move to HAPI FHIR 9 plain-server mode.
 * Every read goes through the same patient access policy and audit log as the REST API.
 */
@RestController
@Transactional(readOnly = true)
@RequestMapping(value = "/fhir/r4", produces = {"application/fhir+json", "application/json"})
@Tag(name = "FHIR R4", description = "Interoperability: Patient, Practitioner, Appointment, Observation, AllergyIntolerance, MedicationRequest")
public class FhirController {

    private static final String MRN_SYSTEM = "urn:hms:mrn";

    private final PatientService patients;
    private final DoctorRepository doctors;
    private final AppointmentService appointments;
    private final ClinicalService clinical;
    private final LabService lab;
    private final AuditService audit;

    FhirController(PatientService patients, DoctorRepository doctors, AppointmentService appointments,
                   ClinicalService clinical, LabService lab, AuditService audit) {
        this.patients = patients;
        this.doctors = doctors;
        this.appointments = appointments;
        this.clinical = clinical;
        this.lab = lab;
        this.audit = audit;
    }

    @GetMapping("/metadata")
    @Operation(summary = "CapabilityStatement (public)")
    public Map<String, Object> metadata() {
        List<Map<String, Object>> resources = new ArrayList<>();
        resources.add(resource("Patient", List.of("_id", "identifier")));
        resources.add(resource("Practitioner", List.of("_id")));
        resources.add(resource("Appointment", List.of("patient")));
        resources.add(resource("Observation", List.of("patient", "category")));
        resources.add(resource("AllergyIntolerance", List.of("patient")));
        resources.add(resource("MedicationRequest", List.of("patient")));
        return map("resourceType", "CapabilityStatement", "status", "active", "kind", "instance",
            "date", Instant.now().toString(), "fhirVersion", "4.0.1", "format", List.of("json"),
            "software", map("name", "HMS API", "version", "1.0.0"),
            "rest", List.of(map("mode", "server",
                "security", map("description", "Bearer JWT from POST /api/v1/auth/token"),
                "resource", resources)));
    }

    @GetMapping("/Patient/{id}")
    @PreAuthorize("@patientAccess.canRead(#id)")
    public Map<String, Object> patient(@PathVariable Long id) {
        audit.record("FHIR_READ", "Patient", id, null);
        return toPatient(patients.load(id));
    }

    @GetMapping("/Patient")
    @PreAuthorize(Roles.PATIENT_READ)
    @Operation(summary = "Search by identifier (MRN), e.g. identifier=urn:hms:mrn|MRN-000001")
    public Map<String, Object> searchPatient(@RequestParam String identifier) {
        String mrn = identifier.contains("|") ? identifier.substring(identifier.indexOf('|') + 1) : identifier;
        var page = patients.search(mrn, org.springframework.data.domain.PageRequest.of(0, 20));
        List<Map<String, Object>> found = page.getContent().stream()
            .filter(s -> mrn.equalsIgnoreCase(s.mrn()))
            .map(s -> toPatient(patients.load(s.id()))).toList();
        return bundle(found);
    }

    @GetMapping("/Practitioner/{id}")
    @PreAuthorize(Roles.ANY_STAFF)
    public Map<String, Object> practitioner(@PathVariable Long id) {
        Doctor d = doctors.findById(id).orElseThrow(() -> ApiException.notFound("Practitioner", id));
        return map("resourceType", "Practitioner", "id", String.valueOf(d.getId()), "active", d.isActive(),
            "name", List.of(map("text", d.getFullName())),
            "qualification", List.of(map("code", map("text", d.getSpecialization()))));
    }

    @GetMapping("/Appointment")
    @PreAuthorize("@patientAccess.canRead(#patient)")
    public Map<String, Object> appointments(@RequestParam Long patient) {
        audit.record("FHIR_SEARCH", "Patient", patient, "Appointment");
        return bundle(appointments.forPatient(patient).stream().map(this::toAppointment).toList());
    }

    @GetMapping("/Observation")
    @PreAuthorize("@patientAccess.canRead(#patient)")
    @Operation(summary = "category=vital-signs or laboratory (both when omitted)")
    public Map<String, Object> observations(@RequestParam Long patient,
                                            @RequestParam(required = false) String category) {
        audit.record("FHIR_SEARCH", "Patient", patient, "Observation " + category);
        List<Map<String, Object>> out = new ArrayList<>();
        if (category == null || category.equals("vital-signs")) {
            clinical.vitalsHistory(patient).forEach(v -> out.addAll(vitals(v)));
        }
        if (category == null || category.equals("laboratory")) {
            lab.forPatient(patient).stream().filter(o -> o.getResultValue() != null).map(this::labObservation)
                .forEach(out::add);
        }
        return bundle(out);
    }

    @GetMapping("/AllergyIntolerance")
    @PreAuthorize("@patientAccess.canRead(#patient)")
    public Map<String, Object> allergies(@RequestParam Long patient) {
        Patient p = patients.load(patient);
        List<Map<String, Object>> out = new ArrayList<>();
        if (p.getAllergies() != null) {
            int i = 0;
            for (String a : p.getAllergies().split("[,;]")) {
                if (!a.isBlank()) {
                    out.add(map("resourceType", "AllergyIntolerance", "id", p.getId() + "-" + (++i),
                        "clinicalStatus", concept("http://terminology.hl7.org/CodeSystem/allergyintolerance-clinical",
                            "active", "Active"),
                        "code", map("text", a.trim()), "patient", ref("Patient", p.getId())));
                }
            }
        }
        return bundle(out);
    }

    @GetMapping("/MedicationRequest")
    @PreAuthorize("@patientAccess.canRead(#patient)")
    public Map<String, Object> medications(@RequestParam Long patient) {
        List<Map<String, Object>> out = new ArrayList<>();
        clinical.prescriptionsFor(patient).forEach(rx -> {
            int i = 0;
            for (var item : rx.getItems()) {
                Map<String, Object> med = item.getRxNormCode() == null ? map("text", item.getDrug())
                    : map("coding", List.of(map("system", "http://www.nlm.nih.gov/research/umls/rxnorm",
                        "code", item.getRxNormCode(), "display", item.getDrug())), "text", item.getDrug());
                out.add(map("resourceType", "MedicationRequest", "id", rx.getId() + "-" + (++i),
                    "status", rx.getStatus().name().toLowerCase(), "intent", "order",
                    "medicationCodeableConcept", med, "subject", ref("Patient", patient),
                    "requester", ref("Practitioner", rx.getDoctor().getId()),
                    "authoredOn", rx.getCreatedAt() == null ? null : rx.getCreatedAt().toString(),
                    "dosageInstruction", List.of(map("text", item.getDose() + " " + item.getRoute() + " "
                        + item.getFrequency() + " for " + item.getDurationDays() + " days"))));
            }
        });
        return bundle(out);
    }

    // ------------------------------------------------------------------ mapping helpers

    private Map<String, Object> toPatient(Patient p) {
        return map("resourceType", "Patient", "id", String.valueOf(p.getId()),
            "meta", map("profile", List.of("http://hl7.org/fhir/us/core/StructureDefinition/us-core-patient")),
            "identifier", List.of(map("system", MRN_SYSTEM, "value", p.getMrn())),
            "active", p.isActive(),
            "name", List.of(map("family", p.getLastName(), "given", List.of(p.getFirstName()))),
            "gender", p.getGender().name().toLowerCase(),
            "birthDate", p.getDateOfBirth().toString(),
            "telecom", p.getPhone() == null ? List.of() : List.of(map("system", "phone", "value", p.getPhone())));
    }

    private Map<String, Object> toAppointment(Appointment a) {
        String status = switch (a.getStatus()) {
            case BOOKED -> "booked";
            case CHECKED_IN -> "checked-in";
            case IN_PROGRESS -> "arrived";
            case COMPLETED -> "fulfilled";
            case CANCELLED -> "cancelled";
            case NO_SHOW -> "noshow";
        };
        return map("resourceType", "Appointment", "id", String.valueOf(a.getId()), "status", status,
            "description", a.getReason(),
            "start", a.getStartTime().atOffset(ZoneOffset.UTC).toString(),
            "end", a.getEndTime().atOffset(ZoneOffset.UTC).toString(),
            "participant", List.of(
                map("actor", ref("Patient", a.getPatient().getId()), "status", "accepted"),
                map("actor", ref("Practitioner", a.getDoctor().getId()), "status", "accepted")));
    }

    private List<Map<String, Object>> vitals(VitalSigns v) {
        String when = v.getRecordedAt().toString();
        Map<String, Object> cat = concept("http://terminology.hl7.org/CodeSystem/observation-category", "vital-signs",
            "Vital Signs");
        List<Map<String, Object>> out = new ArrayList<>();
        out.add(obs(v.getId() + "-hr", cat, "8867-4", "Heart rate", v.getPulse(), "/min", v.getPatientId(), when));
        out.add(obs(v.getId() + "-rr", cat, "9279-1", "Respiratory rate", v.getRespirationRate(), "/min", v.getPatientId(), when));
        out.add(obs(v.getId() + "-spo2", cat, "59408-5", "Oxygen saturation", v.getSpo2(), "%", v.getPatientId(), when));
        out.add(obs(v.getId() + "-temp", cat, "8310-5", "Body temperature", v.getTemperatureC(), "Cel", v.getPatientId(), when));
        out.add(obs(v.getId() + "-sbp", cat, "8480-6", "Systolic blood pressure", v.getSystolicBp(), "mm[Hg]", v.getPatientId(), when));
        out.add(obs(v.getId() + "-news2", map("text", "survey"), "1104051000000101", "NEWS2 score",
            v.getNews2Score(), "{score}", v.getPatientId(), when));
        return out;
    }

    private Map<String, Object> labObservation(LabOrder o) {
        Map<String, Object> m = obs("lab-" + o.getId(),
            concept("http://terminology.hl7.org/CodeSystem/observation-category", "laboratory", "Laboratory"),
            o.getTest().getLoincCode(), o.getTest().getName(), o.getResultValue(), o.getTest().getUnit(),
            o.getPatient().getId(), o.getResultedAt() == null ? null : o.getResultedAt().toString());
        if (o.getFlag() != null) {
            m.put("interpretation", List.of(concept(
                "http://terminology.hl7.org/CodeSystem/v3-ObservationInterpretation", o.getFlag().name(), o.getFlag().name())));
        }
        if (o.getTest().getRefLow() != null || o.getTest().getRefHigh() != null) {
            m.put("referenceRange", List.of(map(
                "low", o.getTest().getRefLow() == null ? null : map("value", o.getTest().getRefLow(), "unit", o.getTest().getUnit()),
                "high", o.getTest().getRefHigh() == null ? null : map("value", o.getTest().getRefHigh(), "unit", o.getTest().getUnit()))));
        }
        return m;
    }

    private static Map<String, Object> obs(String id, Map<String, Object> category, String loinc, String display,
                                           Object value, String unit, Long patientId, String when) {
        return map("resourceType", "Observation", "id", id, "status", "final", "category", List.of(category),
            "code", map("coding", List.of(map("system", "http://loinc.org", "code", loinc, "display", display)),
                "text", display),
            "subject", ref("Patient", patientId), "effectiveDateTime", when,
            "valueQuantity", map("value", value, "unit", unit, "system", "http://unitsofmeasure.org", "code", unit));
    }

    private static Map<String, Object> bundle(List<Map<String, Object>> resources) {
        return map("resourceType", "Bundle", "type", "searchset", "total", resources.size(),
            "entry", resources.stream().map(r -> map("fullUrl", r.get("resourceType") + "/" + r.get("id"),
                "resource", r)).toList());
    }

    private static Map<String, Object> resource(String type, List<String> params) {
        return map("type", type, "interaction", List.of(map("code", "read"), map("code", "search-type")),
            "searchParam", params.stream().map(p -> map("name", p, "type", "token")).toList());
    }

    private static Map<String, Object> concept(String system, String code, String display) {
        return map("coding", List.of(map("system", system, "code", code, "display", display)));
    }

    private static Map<String, Object> ref(String type, Long id) {
        return map("reference", type + "/" + id);
    }

    /** Ordered map that skips null values (FHIR omits empty elements). */
    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            if (kv[i + 1] != null) {
                m.put((String) kv[i], kv[i + 1]);
            }
        }
        return m;
    }
}
