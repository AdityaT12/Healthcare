package com.hms.clinical;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * Drug-allergy and drug-drug interaction checks.
 *
 * IMPORTANT: this rule table is ILLUSTRATIVE and NOT COMPREHENSIVE. NLM's free interaction API was
 * discontinued on 2 January 2024, so production use needs a licensed knowledge base behind
 * {@link InteractionSource}. The table follows the style of the ONC high-priority DDI list.
 */
@Component
public class MedicationSafety {

    public enum Severity { HIGH, MODERATE }

    public record Warning(String type, Severity severity, String message) {
    }

    /** Pluggable data source, so a commercial knowledge base can replace the demo table. */
    public interface InteractionSource {
        List<Warning> interactions(String drugA, String drugB);
    }

    /** Allergy class -> member ingredients. "penicillin" allergy also flags amoxicillin. */
    private static final Map<String, Set<String>> ALLERGY_CLASSES = Map.of(
        "penicillin", Set.of("penicillin", "amoxicillin", "ampicillin", "piperacillin", "cloxacillin"),
        "cephalosporin", Set.of("cephalexin", "cefuroxime", "ceftriaxone", "cefixime"),
        "sulfa", Set.of("sulfamethoxazole", "sulfadiazine", "sulfasalazine"),
        "nsaid", Set.of("ibuprofen", "naproxen", "diclofenac", "aspirin", "ketorolac"),
        "aspirin", Set.of("aspirin"),
        "codeine", Set.of("codeine"),
        "opioid", Set.of("morphine", "codeine", "tramadol", "oxycodone", "fentanyl"));

    private record Pair(String a, String b, Severity severity, String effect) {
    }

    private static final List<Pair> INTERACTIONS = List.of(
        new Pair("warfarin", "aspirin", Severity.HIGH, "major bleeding risk"),
        new Pair("warfarin", "ibuprofen", Severity.HIGH, "major bleeding risk"),
        new Pair("warfarin", "naproxen", Severity.HIGH, "major bleeding risk"),
        new Pair("warfarin", "fluconazole", Severity.HIGH, "raised INR, bleeding risk"),
        new Pair("sildenafil", "nitroglycerin", Severity.HIGH, "severe hypotension"),
        new Pair("sildenafil", "isosorbide", Severity.HIGH, "severe hypotension"),
        new Pair("simvastatin", "clarithromycin", Severity.HIGH, "myopathy / rhabdomyolysis"),
        new Pair("methotrexate", "trimethoprim", Severity.HIGH, "bone-marrow suppression"),
        new Pair("tramadol", "sertraline", Severity.HIGH, "serotonin syndrome"),
        new Pair("tramadol", "fluoxetine", Severity.HIGH, "serotonin syndrome"),
        new Pair("linezolid", "sertraline", Severity.HIGH, "serotonin syndrome"),
        new Pair("lisinopril", "spironolactone", Severity.MODERATE, "hyperkalaemia"),
        new Pair("clopidogrel", "omeprazole", Severity.MODERATE, "reduced antiplatelet effect"),
        new Pair("digoxin", "amiodarone", Severity.MODERATE, "digoxin toxicity"),
        new Pair("metformin", "contrast", Severity.MODERATE, "lactic acidosis risk"));

    private final InteractionSource source = (x, y) -> INTERACTIONS.stream()
        .filter(p -> (x.contains(p.a()) && y.contains(p.b())) || (x.contains(p.b()) && y.contains(p.a())))
        .map(p -> new Warning("INTERACTION", p.severity(),
            "Interaction " + p.a() + " + " + p.b() + ": " + p.effect()))
        .toList();

    /**
     * Checks new drugs against the allergy list, each other, and the patient's current medicines.
     */
    public List<Warning> check(Collection<String> newDrugs, String allergies, Collection<String> currentDrugs) {
        List<Warning> warnings = new ArrayList<>();
        List<String> drugs = newDrugs.stream().map(MedicationSafety::norm).toList();
        List<String> allergyList = allergies == null ? List.of()
            : List.of(allergies.toLowerCase(Locale.ROOT).split("[,;]")).stream().map(String::trim)
                .filter(s -> !s.isEmpty()).toList();

        for (String drug : drugs) {
            for (String allergy : allergyList) {
                Set<String> members = ALLERGY_CLASSES.getOrDefault(allergy, Set.of(allergy));
                if (members.stream().anyMatch(drug::contains)) {
                    warnings.add(new Warning("ALLERGY", Severity.HIGH,
                        "Patient is allergic to " + allergy + "; " + drug + " belongs to that group"));
                }
            }
        }
        for (int i = 0; i < drugs.size(); i++) {
            for (int j = i + 1; j < drugs.size(); j++) {
                warnings.addAll(source.interactions(drugs.get(i), drugs.get(j)));
            }
            for (String current : currentDrugs) {
                warnings.addAll(source.interactions(drugs.get(i), norm(current)));
            }
        }
        return warnings.stream().distinct().toList();
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}
