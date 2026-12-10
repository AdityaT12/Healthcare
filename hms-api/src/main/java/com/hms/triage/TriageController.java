package com.hms.triage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.hms.common.Roles;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;

/**
 * Deterministic, rule-based triage to help the front desk route walk-in patients.
 * It is NAVIGATION, NOT DIAGNOSIS: every result shows the rules that fired, and staff decide.
 */
@RestController
@RequestMapping("/api/v1/triage")
@Tag(name = "Triage (decision support)", description = "Red-flag rules and department routing; staff decide")
public class TriageController {

    public enum Urgency { EMERGENCY, URGENT, SOON, ROUTINE }

    public record TriageRequest(@NotEmpty List<String> symptoms, @Min(0) @Max(120) int age, boolean pregnant) {
    }

    public record TriageResult(Urgency urgency, String department, String advice, List<String> rulesFired,
                               String disclaimer) {
    }

    private record Rule(Set<String> keywords, Urgency urgency, String department, String why) {
    }

    private static final List<Rule> RULES = List.of(
        new Rule(Set.of("chest pain", "chest tightness", "pain spreading to arm"), Urgency.EMERGENCY, "Emergency / Cardiology",
            "possible acute coronary syndrome"),
        new Rule(Set.of("face drooping", "slurred speech", "arm weakness", "sudden numbness"), Urgency.EMERGENCY,
            "Emergency / Neurology", "possible stroke (FAST signs)"),
        new Rule(Set.of("difficulty breathing", "shortness of breath", "cannot breathe", "blue lips"), Urgency.EMERGENCY,
            "Emergency", "breathing difficulty"),
        new Rule(Set.of("severe bleeding", "vomiting blood", "unconscious", "seizure", "suicidal"), Urgency.EMERGENCY,
            "Emergency", "life-threatening red flag"),
        new Rule(Set.of("severe headache", "worst headache", "stiff neck"), Urgency.URGENT, "Emergency / Neurology",
            "possible meningitis or bleed"),
        new Rule(Set.of("high fever", "fever"), Urgency.SOON, "General Medicine", "fever"),
        new Rule(Set.of("abdominal pain", "stomach pain"), Urgency.SOON, "General Surgery", "abdominal pain"),
        new Rule(Set.of("fracture", "broken bone", "sprain", "joint pain"), Urgency.SOON, "Orthopaedics", "injury or joint"),
        new Rule(Set.of("rash", "itching", "skin"), Urgency.ROUTINE, "Dermatology", "skin complaint"),
        new Rule(Set.of("cough", "sore throat", "cold"), Urgency.ROUTINE, "General Medicine", "respiratory symptoms"),
        new Rule(Set.of("toothache"), Urgency.ROUTINE, "Dental", "dental"),
        new Rule(Set.of("eye pain", "blurred vision"), Urgency.SOON, "Ophthalmology", "eye complaint"));

    @PostMapping
    @PreAuthorize(Roles.FRONT_DESK)
    @Operation(summary = "Suggest urgency and department from symptoms (rules shown, not a diagnosis)")
    public TriageResult triage(@Valid @RequestBody TriageRequest req) {
        List<String> text = req.symptoms().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
        List<String> fired = new ArrayList<>();
        Urgency best = Urgency.ROUTINE;
        String dept = "General Medicine";
        boolean anyHit = false;
        for (Rule r : RULES) {
            boolean hit = text.stream().anyMatch(s -> r.keywords().stream().anyMatch(s::contains));
            if (hit) {
                fired.add(r.urgency() + ": " + r.why() + " -> " + r.department());
                // The most urgent rule decides; the first match decides among equals.
                if (!anyHit || r.urgency().ordinal() < best.ordinal()) {
                    best = r.urgency();
                    dept = r.department();
                }
                anyHit = true;
            }
        }
        if (req.age() < 14 && best != Urgency.EMERGENCY) {
            dept = "Paediatrics";
            fired.add("age under 14 -> Paediatrics");
        }
        if (req.pregnant() && best.ordinal() > Urgency.URGENT.ordinal()) {
            best = Urgency.URGENT;
            dept = "Obstetrics & Gynaecology";
            fired.add("pregnant -> raised to URGENT, Obstetrics");
        }
        if (req.age() >= 75 && best == Urgency.ROUTINE && !fired.isEmpty()) {
            best = Urgency.SOON;
            fired.add("age 75+ -> raised to SOON");
        }
        String advice = switch (best) {
            case EMERGENCY -> "Send to Emergency now and alert the emergency team.";
            case URGENT -> "Doctor review within 1 hour.";
            case SOON -> "Book a same-day appointment.";
            case ROUTINE -> "Book a routine appointment.";
        };
        return new TriageResult(best, dept, advice, fired,
            "Decision support only. Rules are listed so staff can check them; a clinician makes the decision.");
    }
}
