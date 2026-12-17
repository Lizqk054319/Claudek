package pl.holovis;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Teksty piosenek z lrclib.net (darmowe, bez klucza). Zsynchronizowane (LRC) albo zwykły tekst. */
public final class Lyrics {
    private Lyrics() {}

    /** Linia tekstu: czas startu (ms), tekst i opcjonalnie czasy startu każdego znaku (rozszerzony LRC ze słowami). */
    public record Line(long t, String text, long[] charT) {
        public Line(long t, String text) { this(t, text, null); }
    }

    private static final Pattern WORD = Pattern.compile("<(\\d{1,3}):(\\d{1,2}(?:[.:]\\d{1,3})?)>");

    /**
     * Ile znaków linii idx jest już "zaśpiewanych" w chwili pos (ułamek = częściowo podświetlona litera).
     * Z czasami słów (rozszerzony LRC) - dokładnie; bez nich - równomiernie przez czas śpiewania linii.
     */
    public static float lit(List<Line> l, int idx, long pos) {
        if (idx < 0 || idx >= l.size()) return 0f;
        Line ln = l.get(idx);
        int n = ln.text().length();
        if (n == 0) return 0f;
        long next = idx + 1 < l.size() ? l.get(idx + 1).t() : ln.t() + 4000;
        if (ln.charT() != null && ln.charT().length == n) {
            long[] ct = ln.charT();
            int k = -1;
            for (int i = 0; i < n; i++) { if (ct[i] <= pos) k = i; else break; }
            if (k < 0) return 0f;
            long end = k + 1 < n ? ct[k + 1] : Math.min(next, ct[k] + 400);
            float f = end > ct[k] ? (pos - ct[k]) / (float) (end - ct[k]) : 1f;
            return k + Math.max(0f, Math.min(1f, f));
        }
        long span = Math.max(300, next - ln.t());
        // śpiewanie zwykle kończy się chwilę przed następną linią
        long sing = Math.min(span, Math.max(600, Math.min((long) (span * 0.85f), n * 140L + 300)));
        float p = (pos - ln.t()) / (float) sing;
        return Math.max(0f, Math.min(1f, p)) * n;
    }

    /** Tekst przykładowy (bez Spotify): własne linijki KosaVisuals do podglądu Cinematic Text. */
    public static final String[] DEMO = {
            "Nad miastem płonie złote niebo",
            "Kosa tnie powietrze, cisza gra",
            "Każdy blok to nowa historia",
            "",
            "A noc rozświetla nam drogę",
            "Świat zbudowany z marzeń",
            "Leci dalej, nie zatrzyma się"};
    public static final long DEMO_STEP = 3600, DEMO_LEN = DEMO_STEP * 7 + 1500;

    /** Czyści tekst (np. po wyłączeniu demo); następny utwór pobierze się od nowa. */
    public static void reset() {
        synchronized (Lyrics.class) { key = ""; }
        lines = List.of();
        state = 0;
    }

    public static void demo() {
        List<Line> l = new ArrayList<>();
        for (int i = 0; i < DEMO.length; i++) l.add(new Line(800 + i * DEMO_STEP, DEMO[i]));
        synchronized (Lyrics.class) { key = "\tdemo"; }
        lines = l;
        state = 2;
    }

    /** 0 brak, 1 ładowanie, 2 zsynchronizowany, 3 zwykły tekst, 4 nie znaleziono */
    public static volatile int state = 0;
    public static volatile List<Line> lines = List.of();

    private static String key = "";
    private static final Pattern TS = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2}(?:[.:]\\d{1,3})?)\\]");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public static void request(String artist, String title, long durMs) {
        String k = artist + "\t" + title;
        synchronized (Lyrics.class) {
            if (k.equals(key)) return;
            key = k;
        }
        state = 1;
        lines = List.of();
        Thread t = new Thread(() -> load(k, artist, title, durMs), "holovis-lyrics");
        t.setDaemon(true);
        t.start();
    }

    public static int indexAt(long posMs) {
        List<Line> l = lines;
        int idx = -1;
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).t() <= posMs + 250) idx = i; else break;
        }
        return idx;
    }

    private static void load(String k, String artist, String title, long durMs) {
        try {
            String url = "https://lrclib.net/api/get?artist_name=" + enc(artist) + "&track_name=" + enc(title)
                    + (durMs > 0 ? "&duration=" + Math.round(durMs / 1000.0) : "");
            String body = get(url);
            JsonObject o = null;
            if (body != null) o = JsonParser.parseString(body).getAsJsonObject();
            if (o == null) {
                String sb = get("https://lrclib.net/api/search?q=" + enc(artist + " " + title));
                if (sb != null) {
                    JsonArray a = JsonParser.parseString(sb).getAsJsonArray();
                    for (JsonElement e : a) {
                        JsonObject c = e.getAsJsonObject();
                        if (has(c, "syncedLyrics")) { o = c; break; }
                        if (o == null && has(c, "plainLyrics")) o = c;
                    }
                }
            }
            synchronized (Lyrics.class) { if (!k.equals(key)) return; }
            if (o != null && has(o, "syncedLyrics")) {
                List<Line> parsed = parseLrc(o.get("syncedLyrics").getAsString());
                if (!parsed.isEmpty()) { lines = parsed; state = 2; return; }
            }
            if (o != null && has(o, "plainLyrics")) {
                List<Line> plain = new ArrayList<>();
                for (String s : o.get("plainLyrics").getAsString().split("\\R")) plain.add(new Line(-1, s.trim()));
                lines = plain;
                state = 3;
                return;
            }
            state = 4;
        } catch (Exception e) {
            synchronized (Lyrics.class) { if (k.equals(key)) state = 4; }
        }
    }

    private static boolean has(JsonObject o, String f) {
        JsonElement e = o.get(f);
        return e != null && !e.isJsonNull() && !e.getAsString().isBlank();
    }

    private static List<Line> parseLrc(String lrc) {
        List<Line> out = new ArrayList<>();
        for (String raw : lrc.split("\\R")) {
            Matcher m = TS.matcher(raw);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                double sec = Double.parseDouble(m.group(2).replace(':', '.'));
                times.add((long) (Long.parseLong(m.group(1)) * 60000L + sec * 1000));
                end = m.end();
            }
            if (times.isEmpty()) continue;
            String rest = raw.substring(end);
            String text;
            long[] charT = null;
            Matcher wm = WORD.matcher(rest);
            if (wm.find()) {
                // rozszerzony LRC: <mm:ss.xx>słowo - czasy pojedynczych słów
                StringBuilder sb = new StringBuilder();
                List<Long> ct = new ArrayList<>();
                wm.reset();
                int last = 0;
                long curT = -1;
                while (true) {
                    boolean found = wm.find();
                    String seg = rest.substring(last, found ? wm.start() : rest.length());
                    for (int i = 0; i < seg.length(); i++) { sb.append(seg.charAt(i)); ct.add(curT); }
                    if (!found) break;
                    double sec = Double.parseDouble(wm.group(2).replace(':', '.'));
                    curT = (long) (Long.parseLong(wm.group(1)) * 60000L + sec * 1000);
                    last = wm.end();
                }
                // znaki przed pierwszym znacznikiem dostają czas linii; spacje na brzegach obcinamy razem z czasami
                String full = sb.toString();
                int a = 0, b = full.length();
                while (a < b && full.charAt(a) == ' ') a++;
                while (b > a && full.charAt(b - 1) == ' ') b--;
                text = full.substring(a, b);
                charT = new long[text.length()];
                for (int i = 0; i < charT.length; i++) {
                    long v = ct.get(a + i);
                    charT[i] = v < 0 ? times.get(0) : v;
                }
                // w obrębie słowa litery rozkładamy równo do startu następnego słowa
                for (int i = 0; i < charT.length; ) {
                    int j = i;
                    while (j < charT.length && charT[j] == charT[i]) j++;
                    long nextT = j < charT.length ? charT[j] : charT[i] + 350;
                    for (int k = i; k < j; k++) charT[k] = charT[i] + (nextT - charT[i]) * (k - i) / Math.max(1, j - i);
                    i = j;
                }
            } else {
                text = rest.trim();
            }
            for (long t : times) out.add(new Line(t, text, charT));
        }
        out.sort(Comparator.comparingLong(Line::t));
        return out;
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    private static String get(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "KosaVisuals/1.1 (Minecraft Fabric mod)")
                    .GET().build();
            HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return r.statusCode() == 200 ? r.body() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
