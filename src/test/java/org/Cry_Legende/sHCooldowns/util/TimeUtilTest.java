package org.Cry_Legende.sHCooldowns.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeUtilTest {

    @Test
    void dureesLues() {
        assertEquals(5_400_000L, TimeUtil.parseTime("1h30m"));
        assertEquals(5_400_000L, TimeUtil.parseTime(" 1H 30 m "));
        assertEquals(2 * 86_400_000L, TimeUtil.parseTime("2j"));
        assertEquals(-1L, TimeUtil.parseTime("bientôt"));
        assertEquals(-1L, TimeUtil.parseTime(""));
    }

    @Test
    void uneDureeLueEnPartieSeRepere() {
        assertTrue(TimeUtil.isWhole("1h30m"));
        assertTrue(TimeUtil.isWhole(" 1H 30 m "));
        assertFalse(TimeUtil.isWhole("1.5h"));
        assertFalse(TimeUtil.isWhole("1h30"));
        assertFalse(TimeUtil.isWhole("24 heures"));
    }
}
