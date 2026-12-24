package org.Cry_Legende.sHCooldowns.listener;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerCommandListenerTest {

    /** « /Fix » posait le délai, puis la même commande relancée en minuscules était refusée : rien n'était réparé. */
    @Test
    void uneCommandeEnMajusculesNeLanceAucunDelai() {
        assertTrue(PlayerCommandListener.unknownToGame("/FIX"));
        assertTrue(PlayerCommandListener.unknownToGame("/Fix all"));
        assertTrue(PlayerCommandListener.unknownToGame("/essentials:FIX"));
        assertFalse(PlayerCommandListener.unknownToGame("/fix"));
        assertFalse(PlayerCommandListener.unknownToGame("/fix ALL"));
        assertFalse(PlayerCommandListener.unknownToGame("/essentials:fix Hand"));
    }
}
