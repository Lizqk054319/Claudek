package pl.holovis;

import java.util.ArrayList;
import java.util.List;

/**
 * Wbudowany profiler: mierzy czas procesora (CPU) każdej części KosaVisuals w każdej klatce
 * i co pół sekundy liczy średnią na klatkę. Wyniki: menu Client → Wydajność oraz /kosa diag.
 * Koszt pomiaru: dwa odczyty zegara na funkcję (pomijalny).
 */
public final class Perf {
    private Perf() {}

    public static final String[] NAMES = {
            "Hitbox", "Kill Effect", "Target Effect", "Damage Numbers", "Hit Color", "Halo", "NameTag",
            "Jump Circles", "World Particles", "TargetHUD (śledzenie)", "Efekty grafiki (przed mobami)",
            "Efekty grafiki", "HUD", "Powiadomienia", "Celownik", "Cinematic Text", "Health Indicators", "Waypointy", "Item Info", "Hit Bubbles"};
    public static final int HITBOX = 0, KILL = 1, TARGET_FX = 2, DMG = 3, HITCOLOR = 4, HALO = 5, NAMETAG = 6,
            JUMP = 7, PARTICLES = 8, TARGET_PROJ = 9, POSTFX_PRE = 10, POSTFX = 11, HUD = 12, TOASTS = 13, CROSSHAIR = 14, CINEMATIC = 15, HEALTH = 16, WAYPOINTS = 17, ITEMINFO = 18, BUBBLES = 19;

    private static final long[] acc = new long[NAMES.length];
    private static final float[] avg = new float[NAMES.length];
    private static int frames;
    private static float frameMs;
    private static long windowStart = System.nanoTime();

    public static void run(int id, Runnable r) {
        long t = System.nanoTime();
        try {
            r.run();
        } finally {
            acc[id] += System.nanoTime() - t;
        }
    }

    /** Wołane raz na klatkę (po narysowaniu HUD). */
    public static void frame() {
        frames++;
        long now = System.nanoTime();
        if (now - windowStart < 500_000_000L) return;
        frameMs = frames == 0 ? 0f : (now - windowStart) / 1_000_000f / frames;
        for (int i = 0; i < acc.length; i++) {
            avg[i] = frames == 0 ? 0f : acc[i] / 1_000_000f / frames;
            acc[i] = 0;
        }
        frames = 0;
        windowStart = now;
    }

    /** Średni czas całej klatki gry (ms) z ostatniego okna pomiaru. */
    public static float frameMs() { return frameMs; }

    /** Łączny czas CPU KosaVisuals na klatkę (ms). */
    public static float totalMs() {
        float s = 0;
        for (float v : avg) s += v;
        return s;
    }

    /** Najcięższe pozycje (malejąco), np. "Efekty grafiki 0,21 ms". */
    public static List<String> top(int n) {
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < avg.length; i++) if (avg[i] >= 0.005f) idx.add(i);
        idx.sort((a, b) -> Float.compare(avg[b], avg[a]));
        List<String> out = new ArrayList<>();
        for (int k = 0; k < Math.min(n, idx.size()); k++) {
            int i = idx.get(k);
            out.add(NAMES[i] + ": " + fmt(avg[i]) + " ms");
        }
        return out;
    }

    public static String fmt(float ms) { return String.format(java.util.Locale.ROOT, "%.2f", ms).replace('.', ','); }
}
