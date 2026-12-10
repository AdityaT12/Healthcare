package com.hms.bloodbank;

import static com.hms.common.BloodGroup.AB_NEG;
import static com.hms.common.BloodGroup.AB_POS;
import static com.hms.common.BloodGroup.A_NEG;
import static com.hms.common.BloodGroup.A_POS;
import static com.hms.common.BloodGroup.B_NEG;
import static com.hms.common.BloodGroup.B_POS;
import static com.hms.common.BloodGroup.O_NEG;
import static com.hms.common.BloodGroup.O_POS;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.hms.bloodbank.BloodBankService.Component;
import com.hms.common.BloodGroup;

class CompatibilityTest {

    @Test
    void redCellsFollowAboRh() {
        assertEquals(Set.of(O_NEG), BloodBankService.compatibleDonors(O_NEG, Component.RED_CELLS));
        assertEquals(EnumSet.allOf(BloodGroup.class), BloodBankService.compatibleDonors(AB_POS, Component.RED_CELLS));
        assertEquals(Set.of(O_NEG, O_POS, B_NEG, B_POS), BloodBankService.compatibleDonors(B_POS, Component.RED_CELLS));
        assertEquals(Set.of(O_NEG, A_NEG), BloodBankService.compatibleDonors(A_NEG, Component.RED_CELLS));
    }

    @Test
    void plasmaIsTheReverseAndIgnoresRh() {
        assertEquals(EnumSet.allOf(BloodGroup.class), BloodBankService.compatibleDonors(O_POS, Component.PLASMA));
        assertEquals(Set.of(AB_NEG, AB_POS), BloodBankService.compatibleDonors(AB_NEG, Component.PLASMA));
        assertEquals(Set.of(A_NEG, A_POS, AB_NEG, AB_POS), BloodBankService.compatibleDonors(A_POS, Component.PLASMA));
    }

    @Test
    void plateletsForRhNegativeRecipientAreRhNegative() {
        assertEquals(Set.of(O_NEG, A_NEG, B_NEG, AB_NEG), BloodBankService.compatibleDonors(O_NEG, Component.PLATELETS));
    }
}
