package com.hms.common;

import java.util.EnumSet;
import java.util.Set;

/** ABO/Rh blood groups with red-cell transfusion compatibility. */
public enum BloodGroup {
    O_NEG, O_POS, A_NEG, A_POS, B_NEG, B_POS, AB_NEG, AB_POS;

    /** Donor groups whose red cells this recipient can safely receive. */
    public Set<BloodGroup> compatibleDonors() {
        return switch (this) {
            case O_NEG -> EnumSet.of(O_NEG);
            case O_POS -> EnumSet.of(O_NEG, O_POS);
            case A_NEG -> EnumSet.of(O_NEG, A_NEG);
            case A_POS -> EnumSet.of(O_NEG, O_POS, A_NEG, A_POS);
            case B_NEG -> EnumSet.of(O_NEG, B_NEG);
            case B_POS -> EnumSet.of(O_NEG, O_POS, B_NEG, B_POS);
            case AB_NEG -> EnumSet.of(O_NEG, A_NEG, B_NEG, AB_NEG);
            case AB_POS -> EnumSet.allOf(BloodGroup.class);
        };
    }

    public String label() {
        return name().replace("_NEG", "-").replace("_POS", "+");
    }
}
