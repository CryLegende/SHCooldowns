package org.Cry_Legende.sHCooldowns.manager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CooldownManagerTest {

    private final CooldownManager manager = new CooldownManager(Logger.getAnonymousLogger());

    @Test
    void unSeulGagnantQuandPlusieursFilsPosentLeMemeCooldown() throws Exception {
        UUID joueur = UUID.randomUUID();
        int fils = 16;
        ExecutorService pool = Executors.newFixedThreadPool(fils);
        for (int tour = 0; tour < 200; tour++) {
            String id = "repair" + tour;
            CountDownLatch depart = new CountDownLatch(1);
            AtomicInteger passes = new AtomicInteger();
            List<Future<?>> taches = new ArrayList<>();
            for (int i = 0; i < fils; i++) {
                taches.add(pool.submit((Callable<Void>) () -> {
                    depart.await();
                    if (manager.tryAcquire(joueur, id, 60_000) == 0) passes.incrementAndGet();
                    return null;
                }));
            }
            depart.countDown();
            for (Future<?> f : taches) f.get();
            assertEquals(1, passes.get(), "un seul passage pour " + id);
        }
        pool.shutdown();
    }

    @Test
    void tempsRestantEtExpiration() throws Exception {
        UUID joueur = UUID.randomUUID();
        assertEquals(0, manager.tryAcquire(joueur, "Repair", 150));
        long reste = manager.tryAcquire(joueur, "repair", 150);
        assertTrue(reste > 0 && reste <= 150, "reste " + reste);
        assertTrue(manager.getRemainingCooldown(joueur, "REPAIR") > 0);
        Thread.sleep(200);
        assertEquals(0, manager.getRemainingCooldown(joueur, "repair"));
        assertEquals(0, manager.tryAcquire(joueur, "repair", 150), "repose après expiration");
        assertEquals(0, manager.tryAcquire(joueur, "autre", 0), "durée nulle : rien posé");
        assertEquals(0, manager.getRemainingCooldown(joueur, "autre"));
    }

    @Test
    void clearRetireEtCompte() {
        UUID joueur = UUID.randomUUID();
        manager.tryAcquire(joueur, "a", 60_000);
        manager.tryAcquire(joueur, "b", 60_000);
        assertEquals(1, manager.clear(joueur, "a"));
        assertEquals(1, manager.clear(joueur, null));
        assertEquals(0, manager.clear(joueur, null));
        assertTrue(manager.getActive(joueur).isEmpty());
    }

    @Test
    void sinkRecoitLesPosesEtLesRetraits() {
        List<String> evenements = new ArrayList<>();
        manager.setSink(new CooldownManager.Sink() {
            @Override
            public void onSet(UUID playerUUID, String cooldownId, long expiryTime) {
                evenements.add("pose " + cooldownId);
            }

            @Override
            public void onClear(UUID playerUUID, String cooldownId) {
                evenements.add("retrait " + cooldownId);
            }
        });
        UUID joueur = UUID.randomUUID();
        manager.tryAcquire(joueur, "Repair", 60_000);
        manager.tryAcquire(joueur, "Repair", 60_000); // refusé : rien en base
        manager.clear(joueur, "REPAIR");
        assertEquals(List.of("pose repair", "retrait repair"), evenements);
    }

    @Test
    void sauvegardeAtomiqueEtRelecture(@TempDir File dossier) throws Exception {
        File fichier = new File(dossier, "cooldowns_data.yml");
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        manager.tryAcquire(a, "repair", 60_000);
        manager.tryAcquire(a, "repair_all", 60_000);
        manager.tryAcquire(b, "kittycannon", 60_000);
        manager.tryAcquire(b, "court", 20);
        Thread.sleep(40);
        assertTrue(manager.isDirty());
        manager.saveCooldowns(fichier, true);
        assertFalse(manager.isDirty());
        assertFalse(new File(dossier, "cooldowns_data.yml.tmp").exists(), "pas de fichier temporaire laissé");

        CooldownManager relu = new CooldownManager(Logger.getAnonymousLogger());
        relu.loadCooldowns(fichier);
        Map<String, Long> actifsA = relu.getActive(a);
        assertEquals(List.of("repair", "repair_all"), List.copyOf(actifsA.keySet()));
        assertEquals(manager.getActive(a), actifsA, "mêmes échéances");
        assertEquals(List.of("kittycannon"), List.copyOf(relu.getActive(b).keySet()), "l'expiré n'est pas écrit");
    }

    @Test
    void plusRienDActifPasDeFichier(@TempDir File dossier) throws Exception {
        File fichier = new File(dossier, "cooldowns_data.yml");
        UUID a = UUID.randomUUID();
        manager.tryAcquire(a, "repair", 60_000);
        manager.saveCooldowns(fichier, true);
        assertTrue(fichier.exists());
        manager.clear(a, null);
        manager.saveCooldowns(fichier, true);
        assertFalse(fichier.exists());
    }

    @Test
    void ancienFichierDuServeurSeRelit(@TempDir File dossier) throws Exception {
        long loin = System.currentTimeMillis() + 3_600_000L;
        File fichier = new File(dossier, "cooldowns_data.yml");
        Files.writeString(fichier.toPath(), "007256b3-0ede-3bd8-9edd-a4ddd3a03a65:\n  repair: " + loin + "\n  Repair_All: " + loin
            + "\nnon-uuid:\n  x: 1\n701ae3bb-a2f8-3fa4-84f0-85b01c1e9341: 5\n");
        manager.loadCooldowns(fichier);
        UUID a = UUID.fromString("007256b3-0ede-3bd8-9edd-a4ddd3a03a65");
        assertEquals(List.of("repair", "repair_all"), List.copyOf(manager.getActive(a).keySet()));
        assertTrue(manager.getActive(UUID.fromString("701ae3bb-a2f8-3fa4-84f0-85b01c1e9341")).isEmpty());
    }

    @Test
    void fusionGardeLEcheanceLaPlusTardive() {
        UUID a = UUID.randomUUID();
        long dans1h = System.currentTimeMillis() + 3_600_000L;
        manager.merge(a, Map.of("Repair", dans1h));
        manager.merge(a, Map.of("repair", dans1h - 1000, "vieux", 1L));
        assertEquals(dans1h, manager.getActive(a).get("repair"));
        assertFalse(manager.getActive(a).containsKey("vieux"));
    }
}
