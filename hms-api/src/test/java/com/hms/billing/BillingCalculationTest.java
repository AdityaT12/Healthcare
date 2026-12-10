package com.hms.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hms.billing.BillingService.ChargeCategory;
import com.hms.billing.BillingService.LineItem;
import com.hms.billing.BillingService.Totals;

class BillingCalculationTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    void taxDiscountAndInsuranceSplit() {
        List<LineItem> lines = List.of(
            new LineItem("Room", ChargeCategory.ROOM, 2, d("1500.00"), true),       // 3000 insurable
            new LineItem("Visit", ChargeCategory.CONSULTATION, 2, d("500.00"), true), // 1000 insurable
            new LineItem("TV rental", ChargeCategory.OTHER, 1, d("1000.00"), false)); // 1000 not insurable
        Totals t = BillingService.calculate(lines, d("500.00"), d("0.05"), d("0.80"));
        assertEquals(d("5000.00"), t.subtotal());
        assertEquals(d("500.00"), t.discount());
        assertEquals(d("225.00"), t.tax());                // 5% of 4500
        assertEquals(d("4725.00"), t.total());
        assertEquals(d("3024.00"), t.insurancePays());     // 4725 x 0.8 (insurable share) x 0.8
        assertEquals(d("1701.00"), t.patientPays());
    }

    @Test
    void noInsuranceMeansPatientPaysAllAndDiscountIsCapped() {
        Totals t = BillingService.calculate(List.of(new LineItem("Lab", ChargeCategory.LAB, 1, d("199.99"), true)),
            d("1000"), d("0.05"), null);
        assertEquals(d("199.99"), t.discount());
        assertEquals(d("0.00"), t.total());
        assertEquals(d("0.00"), t.patientPays());
    }
}
