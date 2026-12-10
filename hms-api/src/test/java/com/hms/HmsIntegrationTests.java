package com.hms;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** End-to-end checks of the safety and security rules, against seeded synthetic data. */
@SpringBootTest(properties = "hms.rate-limit.enabled=false")
@AutoConfigureMockMvc
class HmsIntegrationTests {

    private static final String PASSWORD = "Demo@12345";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private String token(String user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/token").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + user + "@hms.local\",\"password\":\"" + PASSWORD + "\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"accessToken\":\"([^\"]+)\"").matcher(body);
        assertTrue(m.find());
        return "Bearer " + m.group(1);
    }

    private static LocalDate nextWeekday() {
        LocalDate d = LocalDate.now().plusDays(2);
        while (d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    @Test
    void apiNeedsTokenAndCapabilityStatementIsPublic() throws Exception {
        mvc.perform(get("/api/v1/patients")).andExpect(status().isUnauthorized());
        mvc.perform(get("/fhir/r4/metadata")).andExpect(status().isOk())
            .andExpect(jsonPath("$.resourceType").value("CapabilityStatement"))
            .andExpect(jsonPath("$.fhirVersion").value("4.0.1"));
    }

    @Test
    void objectLevelAuthorizationForDoctors() throws Exception {
        // Patient 3 has no appointment with doctor2: the chart is closed (OWASP API1).
        String doc2 = token("doctor2");
        mvc.perform(get("/api/v1/patients/3").header("Authorization", doc2)).andExpect(status().isForbidden());
        mvc.perform(get("/fhir/r4/Patient/3").header("Authorization", doc2)).andExpect(status().isForbidden());
        // Billing staff cannot write prescriptions even for a known patient.
        mvc.perform(post("/api/v1/clinical/patients/3/prescriptions").header("Authorization", token("billing"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"doctorId\":2,\"items\":[{\"drug\":\"Paracetamol\",\"dose\":\"500 mg\",\"route\":\"oral\",\"frequency\":\"TDS\",\"durationDays\":3}]}"))
            .andExpect(status().isForbidden());
    }

    @Test
    void breakTheGlassOpensTheChartAndIsQueuedForReview() throws Exception {
        String doc = token("doctor");
        mvc.perform(get("/api/v1/patients/3").header("Authorization", doc)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/patients/3/emergency-access").header("Authorization", doc)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reasonCode\":\"EMERGENCY_TREATMENT\",\"justification\":\"Child brought in unconscious\",\"currentPassword\":\"wrong\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/patients/3/emergency-access").header("Authorization", doc)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reasonCode\":\"EMERGENCY_TREATMENT\",\"justification\":\"Child brought in unconscious\",\"currentPassword\":\"" + PASSWORD + "\"}"))
            .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/patients/3").header("Authorization", doc)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/break-glass/pending-review").header("Authorization", token("admin")))
            .andExpect(jsonPath("$[0].patientId").value(3));
    }

    @Test
    void bookingPreventsDoubleBookingAndOpensCareTeamAccess() throws Exception {
        String rec = token("reception");
        String start = nextWeekday() + "T10:00:00";
        mvc.perform(post("/api/v1/appointments").header("Authorization", rec).contentType(MediaType.APPLICATION_JSON)
                .content("{\"patientId\":2,\"doctorId\":2,\"start\":\"" + start + "\"}"))
            .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/appointments").header("Authorization", rec).contentType(MediaType.APPLICATION_JSON)
                .content("{\"patientId\":1,\"doctorId\":2,\"start\":\"" + start + "\"}"))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/appointments").header("Authorization", rec).contentType(MediaType.APPLICATION_JSON)
                .content("{\"patientId\":1,\"doctorId\":2,\"start\":\"" + nextWeekday() + "T10:07:00\"}"))
            .andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/patients/2").header("Authorization", token("doctor2"))).andExpect(status().isOk());
    }

    @Test
    void allergyBlocksPrescriptionUntilOverrideReasonGiven() throws Exception {
        String rec = token("reception");
        mvc.perform(post("/api/v1/appointments").header("Authorization", rec).contentType(MediaType.APPLICATION_JSON)
            .content("{\"patientId\":1,\"doctorId\":1,\"start\":\"" + nextWeekday() + "T11:00:00\"}"));
        String doc = token("doctor");
        String rx = "{\"doctorId\":1,%s\"items\":[{\"drug\":\"Amoxicillin 500mg\",\"dose\":\"500 mg\",\"route\":\"oral\",\"frequency\":\"TDS\",\"durationDays\":5}]}";
        mvc.perform(post("/api/v1/clinical/patients/1/prescriptions").header("Authorization", doc)
                .contentType(MediaType.APPLICATION_JSON).content(rx.formatted("")))
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.warnings[0].type").value("ALLERGY"));
        mvc.perform(post("/api/v1/clinical/patients/1/prescriptions").header("Authorization", doc)
                .contentType(MediaType.APPLICATION_JSON)
                .content(rx.formatted("\"overrideReason\":\"Rash only, tolerated before\",")))
            .andExpect(status().isCreated());
    }

    @Test
    void phiIsEncryptedAtRestAndAuditChainIsValid() throws Exception {
        String stored = jdbc.queryForObject("select address from patient where id = 1", String.class);
        assertTrue(stored.startsWith("v1:"), "address must be encrypted in the database");
        mvc.perform(get("/api/v1/patients/1").header("Authorization", token("admin")))
            .andExpect(jsonPath("$.address").value(startsWith("12 MG Road")));
        mvc.perform(get("/api/v1/audit/verify").header("Authorization", token("admin")))
            .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void incompatibleBloodIsBlocked() throws Exception {
        // Patient 1 is B+. Find an A+ red-cell unit id and try to issue it.
        Long unit = jdbc.queryForObject(
            "select id from blood_unit where blood_group = 'A_POS' and component = 'RED_CELLS' and status = 'AVAILABLE' fetch first 1 rows only",
            Long.class);
        mvc.perform(post("/api/v1/blood-bank/units/" + unit + "/issue").header("Authorization", token("nurse"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"patientId\":1,\"verifiedBy\":\"lab@hms.local\"}"))
            .andExpect(status().isUnprocessableContent());
    }

    @Test
    void accountLocksAfterFiveWrongPasswords() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/v1/auth/token").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"lab2@hms.local\",\"password\":\"bad-password\"}"))
                .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/v1/auth/token").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"lab2@hms.local\",\"password\":\"" + PASSWORD + "\"}"))
            .andExpect(status().isLocked());
    }

    @Test
    void dashboardAndOpenApiWork() throws Exception {
        mvc.perform(get("/api/v1/dashboard").header("Authorization", token("admin")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.beds.totalBeds").value(14));
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andExpect(jsonPath("$.info.title").value("Hospital Management System API"));
    }
}
