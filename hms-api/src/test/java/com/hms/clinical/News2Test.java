package com.hms.clinical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.hms.clinical.News2.Consciousness;
import com.hms.clinical.News2.Input;
import com.hms.clinical.News2.Risk;

/** Boundary values from the RCP NEWS2 chart (2017). */
class News2Test {

    @ParameterizedTest(name = "RR {0} -> {1}")
    @CsvSource({"8,3", "9,1", "11,1", "12,0", "20,0", "21,2", "24,2", "25,3"})
    void respiration(int value, int points) {
        assertEquals(points, News2.respiration(value));
    }

    @ParameterizedTest(name = "SpO2 scale 1 {0} -> {1}")
    @CsvSource({"91,3", "92,2", "93,2", "94,1", "95,1", "96,0", "100,0"})
    void spo2Scale1(int value, int points) {
        assertEquals(points, News2.spo2Scale1(value));
    }

    @ParameterizedTest(name = "SpO2 scale 2 {0}, oxygen={1} -> {2}")
    @CsvSource({"83,false,3", "84,false,2", "86,false,1", "88,false,0", "92,true,0", "97,false,0",
        "93,true,1", "94,true,1", "95,true,2", "96,true,2", "97,true,3"})
    void spo2Scale2(int value, boolean oxygen, int points) {
        assertEquals(points, News2.spo2Scale2(value, oxygen));
    }

    @ParameterizedTest(name = "SBP {0} -> {1}")
    @CsvSource({"90,3", "91,2", "100,2", "101,1", "110,1", "111,0", "219,0", "220,3"})
    void systolic(int value, int points) {
        assertEquals(points, News2.systolic(value));
    }

    @ParameterizedTest(name = "pulse {0} -> {1}")
    @CsvSource({"40,3", "41,1", "50,1", "51,0", "90,0", "91,1", "110,1", "111,2", "130,2", "131,3"})
    void pulse(int value, int points) {
        assertEquals(points, News2.pulse(value));
    }

    @ParameterizedTest(name = "temp {0} -> {1}")
    @CsvSource({"35.0,3", "35.1,1", "36.0,1", "36.1,0", "38.0,0", "38.1,1", "39.0,1", "39.1,2"})
    void temperature(double value, int points) {
        assertEquals(points, News2.temperature(value));
    }

    @Test
    void healthyAdultScoresZero() {
        var r = News2.score(new Input(16, 98, false, false, 120, 72, Consciousness.ALERT, 36.8));
        assertEquals(0, r.score());
        assertEquals(Risk.LOW, r.risk());
    }

    @Test
    void singleRedScoreIsLowMedium() {
        var r = News2.score(new Input(16, 98, false, false, 120, 72, Consciousness.VOICE, 36.8));
        assertEquals(3, r.score());
        assertTrue(r.anySingleRedScore());
        assertEquals(Risk.LOW_MEDIUM, r.risk());
    }

    @Test
    void mediumAndHighThresholds() {
        // RR 21 (2) + pulse 111 (2) + temp 38.1 (1) = 5
        assertEquals(Risk.MEDIUM, News2.score(new Input(21, 97, false, false, 120, 111, Consciousness.ALERT, 38.1)).risk());
        // RR 26 (3) + SpO2 91 (3) + SBP 95 (2) + pulse 118 (2) + temp 38.6 (1) = 11
        var high = News2.score(new Input(26, 91, false, false, 95, 118, Consciousness.ALERT, 38.6));
        assertEquals(11, high.score());
        assertEquals(Risk.HIGH, high.risk());
        assertEquals(7, high.breakdown().size());
    }
}
