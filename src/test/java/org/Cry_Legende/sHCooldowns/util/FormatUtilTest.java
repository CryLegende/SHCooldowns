package org.Cry_Legende.sHCooldowns.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FormatUtilTest {

    @Test
    void uneSecondeEntameeCompte() {
        assertEquals("1s", FormatUtil.formatDuration(1));
        assertEquals("1s", FormatUtil.formatDuration(1_000));
        assertEquals("2s", FormatUtil.formatDuration(1_001));
        assertEquals("1m", FormatUtil.formatDuration(59_500));
        assertEquals("0s", FormatUtil.formatDuration(0));
    }

    @Test
    void uniteParUnite() {
        assertEquals("1h 30m 5s", FormatUtil.formatDuration(5_405_000));
        assertEquals("3j", FormatUtil.formatDuration(3 * 86_400_000L));
        assertEquals("2j 23h 59m 59s", FormatUtil.formatDuration(3 * 86_400_000L - 1_000));
    }
}
