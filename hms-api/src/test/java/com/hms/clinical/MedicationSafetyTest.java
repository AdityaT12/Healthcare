package com.hms.clinical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.hms.clinical.MedicationSafety.Severity;

class MedicationSafetyTest {

    private final MedicationSafety safety = new MedicationSafety();

    @Test
    void allergyClassCatchesMemberDrug() {
        var w = safety.check(List.of("Amoxicillin 500mg"), "Penicillin", List.of());
        assertEquals(1, w.size());
        assertEquals("ALLERGY", w.get(0).type());
    }

    @Test
    void interactionWithCurrentMedicine() {
        var w = safety.check(List.of("Ibuprofen 400mg"), null, List.of("Warfarin 5mg"));
        assertTrue(w.stream().anyMatch(x -> x.type().equals("INTERACTION") && x.severity() == Severity.HIGH));
    }

    @Test
    void interactionInsideOnePrescription() {
        var w = safety.check(List.of("Simvastatin 20mg", "Clarithromycin 500mg"), "", List.of());
        assertEquals(1, w.size());
    }

    @Test
    void safeCombinationHasNoWarnings() {
        assertTrue(safety.check(List.of("Paracetamol 500mg"), "sulfa", List.of("Metformin")).isEmpty());
    }
}
