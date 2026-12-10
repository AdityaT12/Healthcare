package com.hms.clinical;

import java.util.ArrayList;
import java.util.List;

/**
 * NEWS2 (National Early Warning Score 2, Royal College of Physicians, 2017).
 * Pure function: every point comes with a stated reason, so a clinician can check the basis.
 * Decision support only; it never replaces clinical judgement.
 */
public final class News2 {

    public enum Consciousness { ALERT, NEW_CONFUSION, VOICE, PAIN, UNRESPONSIVE }

    public enum Risk { LOW, LOW_MEDIUM, MEDIUM, HIGH }

    public record Input(int respirationRate, int spo2, boolean onOxygen, boolean useScale2, int systolicBp,
                        int pulse, Consciousness consciousness, double temperatureC) {
    }

    public record Result(int score, Risk risk, boolean anySingleRedScore, List<String> breakdown, String response) {
    }

    private News2() {
    }

    public static Result score(Input in) {
        List<String> parts = new ArrayList<>();
        int rr = respiration(in.respirationRate());
        int sp = in.useScale2() ? spo2Scale2(in.spo2(), in.onOxygen()) : spo2Scale1(in.spo2());
        int o2 = in.onOxygen() ? 2 : 0;
        int bp = systolic(in.systolicBp());
        int hr = pulse(in.pulse());
        int cns = in.consciousness() == Consciousness.ALERT ? 0 : 3;
        int t = temperature(in.temperatureC());

        parts.add("respiration " + in.respirationRate() + "/min -> " + rr);
        parts.add("SpO2 " + in.spo2() + "% (scale " + (in.useScale2() ? 2 : 1) + ") -> " + sp);
        parts.add((in.onOxygen() ? "on oxygen" : "on air") + " -> " + o2);
        parts.add("systolic BP " + in.systolicBp() + " mmHg -> " + bp);
        parts.add("pulse " + in.pulse() + "/min -> " + hr);
        parts.add("consciousness " + in.consciousness() + " -> " + cns);
        parts.add("temperature " + in.temperatureC() + " C -> " + t);

        int total = rr + sp + o2 + bp + hr + cns + t;
        boolean red = rr == 3 || sp == 3 || bp == 3 || hr == 3 || cns == 3 || t == 3;
        Risk risk;
        String response;
        if (total >= 7) {
            risk = Risk.HIGH;
            response = "Emergency assessment by a critical-care team; consider transfer to a higher level of care.";
        } else if (total >= 5) {
            risk = Risk.MEDIUM;
            response = "Urgent review by a clinician; observations at least every hour.";
        } else if (red) {
            risk = Risk.LOW_MEDIUM;
            response = "Urgent ward-based review (a single parameter scored 3).";
        } else {
            risk = Risk.LOW;
            response = total == 0 ? "Routine observations, at least every 12 hours."
                : "Inform the registered nurse; observations at least every 4-6 hours.";
        }
        return new Result(total, risk, red, parts, response);
    }

    static int respiration(int v) {
        if (v <= 8) return 3;
        if (v <= 11) return 1;
        if (v <= 20) return 0;
        if (v <= 24) return 2;
        return 3;
    }

    static int spo2Scale1(int v) {
        if (v <= 91) return 3;
        if (v <= 93) return 2;
        if (v <= 95) return 1;
        return 0;
    }

    /** Scale 2: only for patients with confirmed hypercapnic respiratory failure, set by a clinician. */
    static int spo2Scale2(int v, boolean onOxygen) {
        if (v <= 83) return 3;
        if (v <= 85) return 2;
        if (v <= 87) return 1;
        if (v <= 92 || !onOxygen) return 0;
        if (v <= 94) return 1;
        if (v <= 96) return 2;
        return 3;
    }

    static int systolic(int v) {
        if (v <= 90) return 3;
        if (v <= 100) return 2;
        if (v <= 110) return 1;
        if (v <= 219) return 0;
        return 3;
    }

    static int pulse(int v) {
        if (v <= 40) return 3;
        if (v <= 50) return 1;
        if (v <= 90) return 0;
        if (v <= 110) return 1;
        if (v <= 130) return 2;
        return 3;
    }

    static int temperature(double v) {
        if (v <= 35.0) return 3;
        if (v <= 36.0) return 1;
        if (v <= 38.0) return 0;
        if (v <= 39.0) return 1;
        return 2;
    }
}
