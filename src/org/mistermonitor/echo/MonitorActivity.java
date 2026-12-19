package org.mistermonitor.echo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Button;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** A LAN-only, dependency-free Android display for the MiSTer Monitor API. */
public class MonitorActivity extends Activity {
    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final long CACHE_LIMIT = 100L * 1024 * 1024;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Set<HttpURLConnection> connections = ConcurrentHashMap.newKeySet();
    private SharedPreferences prefs;
    private Dashboard dashboard;
    private ScheduledExecutorService poller;
    private ExecutorService artworkWorker, detailWorker;
    private volatile String server, identity = "";
    private volatile long sequence = -1;
    private volatile int generation;
    private volatile boolean running, artworkBusy, detailBusy;
    private volatile boolean autoDiscover;
    private volatile long nextDiscoveryAt;
    private boolean discoveryChoiceOpen;
    private String core = "Connecting", rawGame = "", game = "Waiting for MiSTer", connectionText = "Connecting…";
    private String artworkText = "Load a game on your MiSTer";
    private String systemName = "";
    private String gamePath = "";
    /** The server's rom_details for the current game (checksums and ScreenScraper hints), when sent. */
    private JSONObject romDetails;
    private PackCatalog.Game gameMetadata;
    private PackCatalog packCatalog;
    private String packCatalogSystem = "";
    private JSONObject stats, storage, network, achievements;
    /** The game shown before the MiSTer went back to its menu, for the idle screen. */
    private Bitmap lastArtwork;
    private String lastGame = "", lastSystem = "";
    private Bitmap artwork;
    private boolean online, dimmed, immersiveArtwork, settingsOpen;
    private long lastOnline, wakeUntil, nextArtworkAt, nextDetailsAt;
    private int artworkAttempt, page;
    private String lastAchievement = "";
    private long popupUntil;
    /** App version shown in Settings and sent as the User-Agent; keep in step with the manifest. */
    private static final String VERSION = "0.1.9";
    private final SamStatus sam = new SamStatus();
    private final SamControls samControls = new SamControls();
    private ExecutorService controlWorker;
    private boolean controlBusy;
    private AlertDialog samDialog;
    private TextView samDialogStatus;
    private Button[] samButtons;
    private long menuUntil;

    private void updateSam(JSONObject snapshot, long receivedAt) {
        samControls.clear();
        JSONObject value = snapshot.optJSONObject("sam");
        if (value == null) { sam.clear(); refreshSamDialog(); return; }
        sam.update(value.optBoolean("active", false), value.optDouble("next_game_at", Double.NaN),
                snapshot.optDouble("timestamp", Double.NaN), receivedAt);
        sam.setPaused(value.optBoolean("paused", false), value.optDouble("remaining_seconds", Double.NaN), receivedAt);
        sam.setDetails(value.optString("mode", ""), value.optInt("gametimer", 0));
        sam.muted = sam.active && value.optBoolean("muted", false);
        sam.volume = sam.active ? value.optInt("volume", -1) : -1;
        JSONObject ad = value.optJSONObject("commercial");
        sam.commercialTitle = ad == null ? "" : ad.optString("title", "");
        sam.commercialSystem = ad == null ? "" : ad.optString("system", "");
        sam.commercialPath = ad == null ? "" : ad.optString("path", "");
        sam.target = value.optString("target", "");
        JSONObject m82 = value.optJSONObject("m82");
        org.json.JSONArray slots = m82 == null ? null : m82.optJSONArray("slots");
        String[] names = new String[slots == null ? 0 : Math.min(12, slots.length())];
        for (int i = 0; i < names.length; i++) names[i] = slots.optString(i, "");
        sam.setM82(names, m82 == null ? -1 : m82.optInt("slot", -1), m82 != null && m82.optBoolean("kiosk", false));
        org.json.JSONArray actions = value.optJSONArray("controls");
        if (actions != null) for (int i = 0; i < actions.length(); i++) samControls.add(actions.optString(i));
        refreshSamDialog();
    }

    /** Game-detail fields default to on, so a fresh install opens in the details layout. */
    private boolean detail(String key) {
        return prefs.getBoolean(key, true);
    }

    private boolean detailsLayout() {
        return detail("show_year") || detail("show_genre")
                || detail("show_developer") || detail("show_description");
    }

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = SystemClock.elapsedRealtime();
            boolean standby = prefs.getBoolean("standby", true) && !online && !settingsOpen
                    && now - lastOnline >= 180000 && now >= wakeUntil;
            if (standby != dimmed) {
                dimmed = standby;
                WindowManager.LayoutParams params = getWindow().getAttributes();
                params.screenBrightness = dimmed ? 0.04f : -1f;
                getWindow().setAttributes(params);
            }
            dashboard.invalidate();
            refreshSamDialog();
            ui.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("monitor", MODE_PRIVATE);
        server = prefs.getString("server", "");
        autoDiscover = prefs.getBoolean("auto_discover", server.isEmpty());
        if (server.isEmpty()) {
            game = "Finding your MiSTer";
            connectionText = "Searching your local network…";
            artworkText = "Use Settings to enter an address manually";
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showOverLockScreen();
        dashboard = new Dashboard();
        setContentView(dashboard);
        lastOnline = SystemClock.elapsedRealtime();
        fullscreen();
    }

    /**
     * Show the dashboard straight after boot instead of the swipe-up lock screen.
     * A swipe-only lock is dismissed automatically; a PIN, pattern or password
     * still has to be entered, so Android's security is never bypassed.
     */
    private void showOverLockScreen() {
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
            if (keyguard != null && keyguard.isKeyguardLocked() && !keyguard.isKeyguardSecure())
                keyguard.requestDismissKeyguard(this, null);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
    }

    private void fullscreen() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) fullscreen();
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasCategory(android.content.Intent.CATEGORY_HOME)) {
            page = 0;
            immersiveArtwork = false;
            dashboard.invalidate();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        showOverLockScreen();
        startWorkers();
    }

    private void startWorkers() {
        running = true;
        sam.clear();
        samControls.clear(); controlBusy = false;
        menuUntil = 0;
        final int epoch = ++generation;
        artworkBusy = detailBusy = false;
        nextArtworkAt = nextDetailsAt = 0;
        nextDiscoveryAt = 0;
        discoveryChoiceOpen = false;
        poller = Executors.newSingleThreadScheduledExecutor();
        artworkWorker = Executors.newSingleThreadExecutor();
        detailWorker = Executors.newSingleThreadExecutor();
        controlWorker = Executors.newSingleThreadExecutor();
        poller.scheduleWithFixedDelay(() -> poll(epoch), 0, 2, TimeUnit.SECONDS);
        ui.removeCallbacks(clockTick);
        ui.post(clockTick);
    }

    @Override protected void onPause() {
        stopWorkers();
        super.onPause();
    }

    private void stopWorkers() {
        running = false;
        ++generation;
        ui.removeCallbacks(clockTick);
        if (poller != null) poller.shutdownNow();
        if (artworkWorker != null) artworkWorker.shutdownNow();
        if (detailWorker != null) detailWorker.shutdownNow();
        if (controlWorker != null) controlWorker.shutdownNow();
        if (samDialog != null) samDialog.dismiss();
        for (HttpURLConnection c : connections) c.disconnect();
        connections.clear();
    }

    private boolean active(int epoch) { return running && generation == epoch; }

    private void poll(int epoch) {
        String base = server;
        if (base.isEmpty()) { discoverServer(epoch); return; }
        try {
            JSONObject snapshot = json(base, "/status/snapshot", 5000);
            final long receivedAt = SystemClock.elapsedRealtime();
            boolean unchanged = snapshot.optBoolean("unchanged", false);
            if (!snapshot.has("seq") || (!snapshot.has("core") && !unchanged)) throw new IOException("Unexpected server response");
            ui.post(() -> {
                if (!active(epoch) || !base.equals(server)) return;
                online = true;
                lastOnline = SystemClock.elapsedRealtime();
                connectionText = "Connected · v" + snapshot.optString("server_version", "?");
                updateSam(snapshot, receivedAt);
                if (unchanged && !snapshot.has("core")) {
                    requestArtwork(epoch, false); requestDetails(epoch); dashboard.invalidate(); return;
                }
                String nextCore = snapshot.optString("core", "Menu");
                String nextGame = snapshot.optString("game", "");
                gamePath = snapshot.optString("game_path", "");
                systemName = ClientPolicy.gameSystem(snapshot.optString("game_system", ""), snapshot.optString("core_raw", nextCore),
                        snapshot.optBoolean("is_arcade", false), gamePath);
                String nextIdentity = ClientPolicy.identity(base, nextCore, nextGame, snapshot.optString("game_path", ""));
                JSONObject details = snapshot.optJSONObject("rom_details");
                if (details != null || !nextIdentity.equals(identity)) romDetails = details;
                long nextSeq = snapshot.optLong("seq", -1);
                // A seq reset can mean a server restart. Revalidate both identity and generation.
                if (!nextIdentity.equals(identity) || nextSeq != sequence) {
                    String previousIdentity = identity;
                    identity = nextIdentity;
                    sequence = nextSeq;
                    if (!rawGame.isEmpty() && !nextGame.equals(rawGame)) {
                        lastGame = game; lastSystem = core; lastArtwork = artwork;
                        // Left before its cover arrived: use any cover already cached for that game.
                        String style = prefs.getString("cover_style", "box3d");
                        for (String suffix : new String[]{style, "installed", "extra"}) {
                            if (lastArtwork != null) break;
                            File saved = new File(getCacheDir(), ClientPolicy.cacheName(previousIdentity + "\n" + suffix));
                            if (saved.exists()) lastArtwork = decode(saved);
                        }
                    }
                    core = nextCore;
                    rawGame = nextGame;
                    String[] listed = ClientPolicy.titleEntry(amigaTitles(), nextGame);
                    game = nextGame.isEmpty() ? "Choose a game on your MiSTer"
                            : listed != null ? listed[0] : ClientPolicy.cleanTitle(ClientPolicy.withoutListNumber(nextGame, gamePath));
                    if (game.isEmpty()) game = nextGame;
                    artwork = null;
                    gameMetadata = null;
                    artworkText = nextGame.isEmpty() ? "Ready when you are" : "Looking for artwork…";
                    artworkAttempt = 0;
                    nextArtworkAt = nextDetailsAt = 0;
                    achievements = null;
                    lastAchievement = "";
                    popupUntil = 0;
                }
                requestArtwork(epoch, false);
                requestDetails(epoch);
                dashboard.invalidate();
            });
        } catch (Exception e) {
            ui.post(() -> {
                if (!active(epoch)) return;
                online = false;
                sam.clear();
                samControls.clear(); refreshSamDialog();
                connectionText = "Offline · retrying";
                if (autoDiscover && SystemClock.elapsedRealtime() - lastOnline >= 60000 && !settingsOpen) {
                    server = "";
                    nextDiscoveryAt = 0;
                    connectionText = "Searching for your MiSTer…";
                }
                dashboard.invalidate();
            });
        }
    }

    private void discoverServer(int epoch) {
        long now = SystemClock.elapsedRealtime();
        if (!autoDiscover || now < nextDiscoveryAt) return;
        nextDiscoveryAt = now + 15000;
        try {
            java.util.List<String> found = ServerDiscovery.discover();
            ui.post(() -> {
                if (!active(epoch) || !server.isEmpty() || settingsOpen || discoveryChoiceOpen) return;
                if (found.size() == 1) useDiscoveredServer(found.get(0));
                else if (found.size() > 1) {
                    discoveryChoiceOpen = true;
                    new AlertDialog.Builder(this).setTitle("Choose your MiSTer")
                            .setItems(found.toArray(new String[0]), (dialog, which) -> {
                                if (active(epoch)) useDiscoveredServer(found.get(which));
                            }).setNegativeButton("Cancel", null)
                            .setOnDismissListener(dialog -> { discoveryChoiceOpen = false; nextDiscoveryAt = SystemClock.elapsedRealtime() + 60000; })
                            .show();
                } else {
                    game = "MiSTer not found yet";
                    connectionText = "Searching your local network every 15 seconds";
                    artworkText = "Check Wi-Fi or enter an address in Settings";
                }
                dashboard.invalidate();
            });
        } catch (IOException error) {
            ui.post(() -> {
                if (!active(epoch) || !server.isEmpty()) return;
                connectionText = "Discovery unavailable · enter an address in Settings";
                game = "Connect your MiSTer";
                dashboard.invalidate();
            });
        }
    }

    private void useDiscoveredServer(String address) {
        server = address;
        prefs.edit().putString("server", address).putBoolean("auto_discover", true).apply();
        lastOnline = SystemClock.elapsedRealtime();
        game = "Connecting to your MiSTer";
        connectionText = "MiSTer found · connecting…";
    }

    // Version of the fallback cover chain (libretro, LaunchBox, ScreenScraper); 2 = LaunchBox added.

    private static final String EXTRA_SOURCES = "3"; // 3 = Wikipedia lead image


    private void requestArtwork(int epoch, boolean force) {
        if (!online || artworkBusy || rawGame.isEmpty()) return;
        if (!force && (artwork != null || SystemClock.elapsedRealtime() < nextArtworkAt)) return;
        final String wanted = identity, base = server;
        final String requestedGame = ClientPolicy.withoutListNumber(rawGame, gamePath), requestedPath = gamePath;
        final String librarySystem = systemName.isEmpty() ? core : systemName;
        final JSONObject rom = romDetails != null && gamePath.equals(romDetails.optString("path", gamePath)) ? romDetails : null;
        final String[] ssLogin = {prefs.getString("ss_devid", ""), prefs.getString("ss_devpassword", ""),
                prefs.getString("ss_user", ""), prefs.getString("ss_password", "")};
        final String catalogSystem = ClientPolicy.discSystem(PackCatalog.system(librarySystem), requestedPath);
        final String style = prefs.getString("cover_style", "box3d");
        final long wantedSeq = sequence;
        artworkBusy = true;
        artworkWorker.execute(() -> {
            Bitmap image = null;
            String message = style.equals("box3d") ? "3D box art" : "2D cover";
            boolean validated = true;
            PackCatalog.Game metadata = null;
            try {
                if (!catalogSystem.isEmpty()) {
                    if (packCatalog == null || !catalogSystem.equals(packCatalogSystem)) {
                        loadCatalog(catalogSystem, epoch);
                    }
                    synchronized (MonitorActivity.this) {
                        if (catalogSystem.equals(packCatalogSystem) && packCatalog != null)
                            metadata = packCatalog.resolve(requestedGame, requestedPath, rom == null ? "" : rom.optString("crc32"));
                    }
                }
            } catch (Exception unavailable) { /* Local artwork still works without Internet or a published pack. */ }
            // Systems with a bundled LaunchBox table (X68000): its details, keyed by the MGL name.
            final String[] launchBox = ClientPolicy.hasGameTable(librarySystem) ? launchBoxEntry(requestedGame, requestedPath) : null;
            if (metadata == null && launchBox != null && !launchBox[7].isEmpty())
                metadata = PackCatalog.Game.of(launchBox[0], launchBox[1], launchBox[2], launchBox[3], launchBox[7] + " (LaunchBox)");
            // No pack details (DOS, computers, games the packs lack): the game's Wikipedia article, if it has one.
            if (metadata == null && !requestedGame.trim().toLowerCase(java.util.Locale.ROOT).startsWith("demo:")) {
                String[] listed = ClientPolicy.titleEntry(amigaTitles(), requestedGame);
                try { metadata = wikiDetails(listed != null ? listed[0] : ClientPolicy.cleanTitle(requestedGame), epoch); }
                catch (Exception unavailable) { /* Details are optional. */ }
            }
            File cache = new File(getCacheDir(), ClientPolicy.cacheName(wanted + "\n" + style));
            try {
                if (!force && cache.exists()) {
                    image = decode(cache);
                    if (image != null) cache.setLastModified(System.currentTimeMillis());
                }
                if (image == null) {
                    byte[] bytes = null;
                    if (metadata != null && !metadata.key.isEmpty()) { // Wikipedia details carry no pack cover
                        try { bytes = get(PackCatalog.coverUrl(catalogSystem, style, metadata.key), 8000, MAX_IMAGE_BYTES); }
                        catch (IOException unavailable) {}
                    }
                    if (bytes == null) {
                        // A local pack may contain a different style. Keep its cache separate.
                        cache = new File(getCacheDir(), ClientPolicy.cacheName(wanted + "\ninstalled"));
                        if (!force && cache.exists()) image = decode(cache);
                        message = "Installed cover · selected style unavailable";
                        if (image == null) {
                            try { bytes = get(base + "/media/artwork", 20000, MAX_IMAGE_BYTES); }
                            catch (HttpFailure missing) {
                                if (missing.code != 404) throw missing;
                                String extra = catalogSystem.isEmpty() ? librarySystem : catalogSystem;
                                // Neither pack has it: try libretro-thumbnails, named after the ROM file, then
                                // the same name with its extra tags dropped ("(Rev 1)", "[!]", ...).
                                // Versioned: bump EXTRA_SOURCES when the fallback chain changes, so covers cached from an older chain are looked up again.
                                cache = new File(getCacheDir(), ClientPolicy.cacheName(wanted + "\nextra" + EXTRA_SOURCES));
                                if (!force && cache.exists()) image = decode(cache);
                                message = "Cover from another source";
                                java.util.List<String> libretro = ClientPolicy.libretroCoverUrls(extra, requestedPath);
                                String repo = ClientPolicy.libretroRepo(extra);
                                // The translation table names the exact libretro image for SAM's Amiga names.
                                String[] listed = ClientPolicy.titleEntry(amigaTitles(), requestedGame);
                                if (listed != null) {
                                    String url = ClientPolicy.libretroCoverUrl(extra, "/" + listed[1] + ".x");
                                    if (url != null) { libretro = new java.util.ArrayList<>(libretro); libretro.add(0, url); }
                                }
                                if (image == null && !repo.isEmpty() && (ClientPolicy.libretroNeedsTitleIndex(repo) || requestedPath.isEmpty())) {
                                    // DOS thumbnails use free-form titles, and SAM names some games without a file
                                    // (Amiga): match the game and file names against the repository's title list.
                                    try {
                                        java.util.List<String> titles = libretroTitles(repo, epoch);
                                        String stem = requestedPath.replace('\\', '/');
                                        stem = stem.substring(stem.lastIndexOf('/') + 1).replaceFirst("\\.[^.]+$", "");
                                        java.util.List<String> found = new java.util.ArrayList<>();
                                        for (String name : new String[]{requestedGame, stem}) {
                                            String title = ClientPolicy.bestLibretroTitle(titles, name);
                                            String url = title == null ? null : ClientPolicy.libretroCoverUrl(extra, "/" + title + ".x");
                                            if (url != null && !found.contains(url)) found.add(url);
                                        }
                                        java.util.List<String> extras = new java.util.ArrayList<>(found);
                                        for (String url : found) extras.add(url.replace("/Named_Boxarts/", "/Named_Titles/"));
                                        for (String url : found) extras.add(url.replace("/Named_Boxarts/", "/Named_Snaps/"));
                                        extras.addAll(libretro);
                                        libretro = extras;
                                    } catch (IOException unavailable) { /* Fall back to the file-name lookups. */ }
                                }
                                if (image == null)
                                    for (String fallback : libretro) {
                                        if (!fallback.contains("/Named_Boxarts/")) continue;
                                        try { bytes = get(fallback, 8000, MAX_IMAGE_BYTES); message = "libretro thumbnail"; break; }
                                        catch (IOException unavailable) { bytes = null; }
                                    }
                                // Then LaunchBox's box (bundled table, X68000).
                                String launchBoxBox = launchBox == null ? null : ClientPolicy.launchBoxImageUrl(launchBox[4]);
                                if (image == null && bytes == null && launchBoxBox != null) {
                                    try { bytes = get(launchBoxBox, 8000, MAX_IMAGE_BYTES); message = "LaunchBox cover"; }
                                    catch (IOException unavailable) { bytes = null; }
                                }
                                // Then ScreenScraper, when the user has entered an account.
                                if (image == null && bytes == null) {
                                    bytes = screenScraperCover(ssLogin, extra, requestedGame, requestedPath, rom, style);
                                    if (bytes != null) message = "ScreenScraper cover";
                                }
                                // Then the Wikipedia article's lead image (box art or arcade flyer), when the details came from there.
                                if (image == null && bytes == null && metadata != null && !metadata.image.isEmpty()) {
                                    try { bytes = get(metadata.image, 8000, MAX_IMAGE_BYTES); message = "Wikipedia cover"; }
                                    catch (IOException unavailable) { bytes = null; }
                                }
                                // Still no box art: the game's title screen or a screenshot from libretro.
                                if (image == null && bytes == null)
                                    for (String fallback : libretro) {
                                        if (fallback.contains("/Named_Boxarts/")) continue;
                                        try { bytes = get(fallback, 8000, MAX_IMAGE_BYTES); message = "libretro title screen"; break; }
                                        catch (IOException unavailable) { bytes = null; }
                                    }
                                String launchBoxTitle = launchBox == null ? null : ClientPolicy.launchBoxImageUrl(launchBox[6]);
                                if (image == null && bytes == null && launchBoxTitle != null) {
                                    try { bytes = get(launchBoxTitle, 8000, MAX_IMAGE_BYTES); message = "LaunchBox title screen"; }
                                    catch (IOException unavailable) { bytes = null; }
                                }
                                if (image == null && bytes == null) throw missing;
                            }
                        }
                    } else message = style.equals("box3d") ? "3D box art" : "2D cover";
                    // Artwork API serves the current game; verify it still matches our request.
                    JSONObject after = json(base, "/status/snapshot", 5000);
                    String afterId = ClientPolicy.identity(base, after.optString("core"), after.optString("game"), after.optString("game_path"));
                    validated = ClientPolicy.acceptsArtwork(wanted, wantedSeq, afterId, after.optLong("seq", -1));
                    if (image == null && validated && active(epoch)) {
                        File temporary = new File(getCacheDir(), cache.getName() + "." + epoch + ".tmp");
                        try (FileOutputStream out = new FileOutputStream(temporary)) { out.write(bytes); }
                        image = decode(temporary);
                        if (image == null) { temporary.delete(); throw new IOException("Unsupported image"); }
                        if (!active(epoch)) { temporary.delete(); throw new IOException("Cancelled"); }
                        if (!temporary.renameTo(cache)) {
                            cache.delete();
                            if (!temporary.renameTo(cache)) temporary.delete();
                        }
                        trimCache();
                    }
                }
            } catch (HttpFailure e) {
                message = e.code == 404 ? "No artwork in the MiSTer pack · tap to retry" : "Artwork server error · tap to retry";
            } catch (Exception e) {
                message = "Artwork lookup is slow · tap to retry";
            }
            final Bitmap loaded = image;
            final PackCatalog.Game loadedMetadata = metadata;
            final String status = message;
            final boolean safe = validated;
            ui.post(() -> {
                if (!active(epoch)) return;
                artworkBusy = false;
                if (!ClientPolicy.acceptsArtwork(wanted, wantedSeq, identity, sequence)) {
                    requestArtwork(epoch, false);
                    return;
                }
                if (safe && loaded != null) {
                    artwork = loaded;
                    artworkText = status;
                } else {
                    artworkText = safe ? status : "Game changed · refreshing artwork";
                    nextArtworkAt = SystemClock.elapsedRealtime() + ClientPolicy.retryDelay(++artworkAttempt);
                }
                gameMetadata = safe ? loadedMetadata : null;
                dashboard.invalidate();
            });
        });
    }

    private synchronized void loadCatalog(String system, int epoch) throws IOException {
        if (packCatalog != null && system.equals(packCatalogSystem)) return;
        String catalogBase = PackCatalog.base(system, "box2d");
        String info = catalogText(catalogBase + "gameinfo.tsv", epoch);
        String index = "", synopsis = "";
        try { index = catalogText(catalogBase + "index.tsv", epoch); } catch (IOException unavailable) {}
        try { synopsis = catalogText(catalogBase + "synopsis_en.tsv", epoch); } catch (IOException unavailable) {}
        if (!active(epoch)) throw new IOException("Cancelled");
        packCatalog = new PackCatalog(index, info, synopsis);
        packCatalogSystem = system;
    }

    /** Year, genre, developer and lead paragraph from the game's English Wikipedia article; null when none fits. */
    private PackCatalog.Game wikiDetails(String title, int epoch) throws Exception {
        if (title.trim().isEmpty()) return null;
        org.json.JSONArray hits = new JSONObject(catalogText(ClientPolicy.wikiSearchUrl(title), epoch))
                .getJSONObject("query").getJSONArray("search");
        for (int i = 0; i < hits.length(); i++) {
            String page = hits.getJSONObject(i).optString("title");
            if (!ClientPolicy.wikiAccepts(title, page, "video game")) continue; // title check before fetching
            JSONObject summary = new JSONObject(catalogText(ClientPolicy.wikiSummaryUrl(page), epoch));
            String shortDescription = summary.optString("description");
            if (!ClientPolicy.wikiAccepts(title, page, shortDescription)) continue;
            String extract = summary.optString("extract").trim();
            if (extract.isEmpty()) continue;
            JSONObject lead = summary.optJSONObject("thumbnail");
            if (lead == null) lead = summary.optJSONObject("originalimage");
            return PackCatalog.Game.of(page, ClientPolicy.wikiYear(shortDescription), ClientPolicy.wikiGenre(extract),
                    ClientPolicy.wikiDeveloper(extract), extract + " (Wikipedia)",
                    ClientPolicy.wikiImageUrl(lead == null ? "" : lead.optString("source")));
        }
        return null;
    }

    private java.util.Map<String, String[]> amigaTitleTable;

    /** SAM Amiga name -> {display title, libretro name}, from res/raw/amiga_titles.tsv; read once. */
    private synchronized java.util.Map<String, String[]> amigaTitles() {
        if (amigaTitleTable == null) {
            try (InputStream in = getResources().openRawResource(getResources().getIdentifier("amiga_titles", "raw", getPackageName()));
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                amigaTitleTable = ClientPolicy.titleTable(new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException unreadable) {
                amigaTitleTable = new java.util.HashMap<>();
            }
        }
        return amigaTitleTable;
    }

    private java.util.Map<String, String[]> x68000Table;

    /** LaunchBox entry for an X68000 game, by MGL name (the game name, else the file name); null when absent. */
    private synchronized String[] launchBoxEntry(String game, String path) {
        if (x68000Table == null) {
            try (InputStream in = getResources().openRawResource(getResources().getIdentifier("x68000_games", "raw", getPackageName()));
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                x68000Table = ClientPolicy.gameTable(new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException unreadable) {
                x68000Table = new java.util.HashMap<>();
            }
        }
        String[] entry = ClientPolicy.titleEntry(x68000Table, game);
        if (entry == null && path != null) {
            String stem = path.replace('\\', '/');
            stem = stem.substring(stem.lastIndexOf('/') + 1).replaceFirst("\\.[^.]+$", "");
            entry = ClientPolicy.titleEntry(x68000Table, stem);
        }
        return entry;
    }

    private final java.util.Map<String, java.util.List<String>> libretroTitleCache = new java.util.HashMap<>();

    /** Box-art titles of a libretro-thumbnails repository, from the GitHub tree API; cached for a week. */
    private java.util.List<String> libretroTitles(String repo, int epoch) throws IOException {
        synchronized (libretroTitleCache) {
            java.util.List<String> known = libretroTitleCache.get(repo);
            if (known != null) return known;
        }
        String api = "https://api.github.com/repos/libretro-thumbnails/" + repo + "/git/trees/";
        String sha = ClientPolicy.gitTreeSha(catalogText(api + "master", epoch), "Named_Boxarts");
        if (sha.isEmpty()) throw new IOException("No box-art folder");
        java.util.List<String> titles = ClientPolicy.gitTreeImages(catalogText(api + sha, epoch));
        if (titles.isEmpty()) throw new IOException("Empty box-art list");
        synchronized (libretroTitleCache) { libretroTitleCache.put(repo, titles); }
        return titles;
    }

    private String catalogText(String url, int epoch) throws IOException {
        File file = new File(getCacheDir(), ClientPolicy.cacheName("catalog\n" + url).replace(".img", ".tsv"));
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < 7L * 86400000)
            return new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        byte[] bytes;
        try { bytes = get(url, 4000, 8 * 1024 * 1024); }
        catch (IOException unavailable) {
            if (file.exists()) return new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            throw unavailable;
        }
        if (!active(epoch)) throw new IOException("Cancelled");
        File temporary = new File(getCacheDir(), file.getName() + "." + epoch + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) { output.write(bytes); }
        if (!active(epoch)) { temporary.delete(); throw new IOException("Cancelled"); }
        if (!temporary.renameTo(file)) { file.delete(); if (!temporary.renameTo(file)) temporary.delete(); }
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    private Bitmap decode(File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (bounds.outWidth / options.inSampleSize > 1600 || bounds.outHeight / options.inSampleSize > 1600)
            options.inSampleSize *= 2;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private void trimCache() {
        File[] files = getCacheDir().listFiles((dir, name) -> name.endsWith(".img"));
        if (files == null) return;
        Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long total = 0;
        for (File f : files) total += f.length();
        for (File f : files) {
            if (total <= CACHE_LIMIT) break;
            long length = f.length();
            if (f.delete()) total -= length;
        }
    }

    private void requestDetails(int epoch) {
        if (detailBusy || SystemClock.elapsedRealtime() < nextDetailsAt) return;
        detailBusy = true;
        nextDetailsAt = SystemClock.elapsedRealtime() + 10000;
        final String base = server, wanted = identity;
        final long wantedSeq = sequence;
        detailWorker.execute(() -> {
            JSONObject sys = tryJson(base, "/status/system");
            JSONObject disk = tryJson(base, "/status/storage");
            JSONObject net = tryJson(base, "/status/network");
            JSONObject ra = tryJson(base, "/status/retroachievements");
            // Achievement payloads are current-state APIs too. Reject old-game responses.
            JSONObject after = tryJson(base, "/status/snapshot");
            boolean matched = after != null && ClientPolicy.acceptsArtwork(wanted, wantedSeq,
                    ClientPolicy.identity(base, after.optString("core"), after.optString("game"), after.optString("game_path")), after.optLong("seq", -1));
            ui.post(() -> {
                if (!active(epoch)) return;
                detailBusy = false;
                if (!base.equals(server)) return;
                stats = sys;
                storage = disk;
                network = net;
                if (matched && ClientPolicy.acceptsArtwork(wanted, wantedSeq, identity, sequence)) {
                    int oldCounter = achievements == null ? -1 : achievements.optInt("event_counter", 0);
                    achievements = ra;
                    if (ra != null && oldCounter >= 0 && ra.optInt("event_counter", 0) > oldCounter) {
                        lastAchievement = ra.optString("last_unlock_title", "Achievement unlocked");
                        popupUntil = SystemClock.elapsedRealtime() + 8000;
                    }
                }
                dashboard.invalidate();
            });
        });
    }

    private JSONObject tryJson(String base, String path) {
        try { return json(base, path, 5000); } catch (Exception e) { return null; }
    }

    private JSONObject json(String base, String path, int timeout) throws Exception {
        return new JSONObject(new String(get(base + path, timeout, 1024 * 1024), java.nio.charset.StandardCharsets.UTF_8));
    }

    private byte[] get(String url, int timeout, int limit) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        connections.add(c);
        try {
            c.setConnectTimeout(4000);
            c.setReadTimeout(timeout);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "MiSTerMonitorAndroid/" + VERSION + " (+https://github.com/mrchrisster/MiSTer_Monitor_EchoShow)");
            int code = c.getResponseCode();
            if (code != 200) throw new HttpFailure(code);
            if (c.getContentLengthLong() > limit) throw new IOException("Response too large");
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                int size;
                while ((size = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
                    if (out.size() + size > limit) throw new IOException("Response too large");
                    out.write(buffer, 0, size);
                }
                return out.toByteArray();
            }
        } finally { connections.remove(c); c.disconnect(); }
    }

    /** ScreenScraper cover bytes for a game, or null. Exact match first; a title search only when names agree. */
    private byte[] screenScraperCover(String[] login, String system, String name, String path, JSONObject rom, String style) {
        for (String part : login) if (part.isEmpty()) return null;
        int id = ClientPolicy.screenScraperSystem(system);
        if (id == 0) return null;
        String file = path.replace('\\', '/'); file = file.substring(file.lastIndexOf('/') + 1);
        String romName = rom != null && !rom.optString("ss_romnom").isEmpty() ? rom.optString("ss_romnom") : file;
        if (romName.isEmpty()) romName = name;
        JSONObject game = null;
        try {
            String url = ClientPolicy.screenScraperInfoUrl(login, id, romName, rom == null ? 0 : rom.optLong("size", 0),
                    rom == null ? "" : rom.optString("crc32"), rom == null ? "" : rom.optString("md5"), rom == null ? "" : rom.optString("sha1"));
            JSONObject response = new JSONObject(new String(get(url, 15000, 2_000_000), java.nio.charset.StandardCharsets.UTF_8)).optJSONObject("response");
            if (response != null) game = response.optJSONObject("jeu");
        } catch (Exception notFound) { /* 404 means no exact match; quota and login errors fall through quietly. */ }
        String title = rom != null && !rom.optString("search_name").isEmpty() ? rom.optString("search_name") : ClientPolicy.cleanTitle(name);
        if (game == null && (rom == null || !rom.optBoolean("container_image", false)) && !title.isEmpty()) {
            try {
                JSONObject response = new JSONObject(new String(get(ClientPolicy.screenScraperSearchUrl(login, id, title), 15000, 4_000_000),
                        java.nio.charset.StandardCharsets.UTF_8)).optJSONObject("response");
                org.json.JSONArray games = response == null ? null : response.optJSONArray("jeux");
                // A text search always returns something, so only accept a game whose name matches.
                for (int i = 0; games != null && i < games.length() && game == null; i++) {
                    org.json.JSONArray names = games.optJSONObject(i) == null ? null : games.optJSONObject(i).optJSONArray("noms");
                    for (int n = 0; names != null && n < names.length(); n++)
                        if (ClientPolicy.sameTitle(names.optJSONObject(n).optString("text"), title)) { game = games.optJSONObject(i); break; }
                }
            } catch (Exception unavailable) { return null; }
        }
        if (game == null) return null;
        java.util.List<String[]> media = new java.util.ArrayList<>();
        org.json.JSONArray rows = game.optJSONArray("medias");
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null) media.add(new String[]{row.optString("type"), row.optString("region"), row.optString("url")});
        }
        String url = ClientPolicy.pickScreenScraperMedia(media, style, ClientPolicy.screenScraperRegions(file.isEmpty() ? name : file));
        if (url == null) return null;
        try { return get(url + (url.contains("?") ? "&" : "?") + "maxwidth=800", 20000, MAX_IMAGE_BYTES); }
        catch (IOException unavailable) { return null; }
    }

    private static class HttpFailure extends IOException {
        final int code;
        HttpFailure(int code) { super("HTTP " + code); this.code = code; }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void openSamControls() {
        if (samDialog != null) return;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(dp(16), dp(8), dp(16), dp(12));
        samDialogStatus = new TextView(this); samDialogStatus.setTextSize(13);
        samDialogStatus.setTextColor(Color.rgb(185, 197, 213)); panel.addView(samDialogStatus);
        samButtons = new Button[4];
        String[] labels = {"Next game\nPick another game", "Play this game\nStop SAM and take over", "Pause\nHold the countdown", "Ignore this game\nExclude from future selections"};
        for (int row = 0; row < 2; row++) {
            LinearLayout line = new LinearLayout(this); line.setOrientation(LinearLayout.HORIZONTAL);
            for (int column = 0; column < 2; column++) {
                final int index = row * 2 + column;
                Button button = new Button(this); button.setText(labels[index]); button.setTextSize(14); button.setAllCaps(false);
                button.setPadding(dp(8), dp(8), dp(8), dp(8));
                button.setTextColor(index == 1 ? Color.rgb(17, 25, 35) : Color.rgb(240, 245, 252));
                button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(index == 1 ? Color.rgb(208, 222, 238) : Color.rgb(37, 46, 59)));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(88), 1); params.setMargins(dp(4), dp(6), dp(4), 0);
                line.addView(button, params); samButtons[index] = button;
                button.setOnClickListener(view -> {
                    if (index == 3) confirmIgnore();
                    else sendSamCommand(index == 0 ? "next" : index == 1 ? "play" : sam.paused ? "resume" : "pause");
                });
            }
            panel.addView(line);
        }
        samDialog = new AlertDialog.Builder(this).setTitle("Attract mode").setView(panel).setNegativeButton("Close", null).create();
        samDialog.setOnDismissListener(dialog -> { samDialog = null; samButtons = null; samDialogStatus = null; }); samDialog.show();
        samDialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.rgb(26, 32, 41)));
        samDialog.getWindow().setLayout(Math.min(dp(420), getResources().getDisplayMetrics().widthPixels - dp(24)), WindowManager.LayoutParams.WRAP_CONTENT);
        refreshSamDialog();
    }

    private void refreshSamDialog() {
        if (dashboard != null) dashboard.invalidate(); // the on-screen SAM buttons follow the same state
        if (samDialogStatus == null || samButtons == null) return;
        String status;
        if (!online) status = "MiSTer disconnected";
        else if (!sam.active) status = "SAM status unavailable or inactive";
        else if (!samControls.available()) status = "This Monitor server does not support SAM controls yet.";
        else if (controlBusy) status = "Sending command…";
        else if (sam.paused) status = "Paused · game continues running";
        else if (sam.hasCountdown()) { long seconds = sam.remainingSeconds(SystemClock.elapsedRealtime()); status = String.format(Locale.US, "Next game in %d:%02d", seconds / 60, seconds % 60); }
        else status = "SAM active · no countdown";
        samDialogStatus.setText(status);
        String[] actions = {"next", "play", sam.paused ? "resume" : "pause", "ignore"};
        for (int i = 0; i < actions.length; i++) { boolean enabled = samAllows(actions[i]); samButtons[i].setEnabled(enabled); samButtons[i].setAlpha(enabled ? 1f : .45f); }
        samButtons[2].setText(sam.paused ? "Resume\nContinue the countdown" : "Pause\nHold the countdown");
    }

    /** Commands target a specific game file; between games (an empty path) there is nothing to target. */
    private boolean samAllows(String action) {
        String target = samTarget();
        return (target.startsWith("/") || target.startsWith("samd:")) && samControls.allows(action, online, sam.active, controlBusy);
    }

    /** What SAM is playing, as commands must name it: the server's advertised target, else the file. */
    private String samTarget() {
        if (!sam.target.isEmpty()) return sam.target;
        if (sam.video() && !sam.commercialPath.isEmpty()) return sam.commercialPath;
        return gamePath == null ? "" : gamePath;
    }

    /** Asks before excluding the current game from future attract mode selections, then sends "ignore". */
    private void confirmIgnore() {
        if (!samAllows("ignore")) return;
        final String selected = identity, base = server; final long selectedSeq = sequence;
        new AlertDialog.Builder(this).setTitle("Ignore this game?").setMessage(game + " will be excluded from future attract mode selections.")
            .setNegativeButton("Cancel", null).setPositiveButton("Ignore & next", (dialog, which) -> {
                if (!selected.equals(identity) || !base.equals(server) || selectedSeq != sequence) {
                    android.widget.Toast.makeText(this, "The game changed. Try again.", android.widget.Toast.LENGTH_LONG).show(); return;
                }
                sendSamCommand("ignore");
            }).show();
    }

    private void sendSamCommand(String action) {
        if (!samAllows(action) || controlWorker == null) return;
        final String base = server, selected = identity, path = samTarget();
        final long expectedSeq = sequence; final int epoch = generation;
        controlBusy = true; refreshSamDialog();
        controlWorker.execute(() -> {
            String error = null;
            int newVolume = -1;
            try {
                if (!active(epoch) || !base.equals(server) || !selected.equals(identity) || sequence != expectedSeq) throw new IOException("The game changed. Try again.");
                JSONObject reply = SamControlHttp.send(base, action, expectedSeq, path, connections);
                if (reply != null && reply.has("volume")) newVolume = reply.optInt("volume", -1);
            } catch (Exception failure) {
                error = failure instanceof java.net.SocketTimeoutException ? "No acknowledgement. Check SAM before trying again." : failure.getMessage();
                if (error == null) error = "Could not send SAM command.";
            }
            final String result = error;
            final int reportedVolume = newVolume;
            ui.post(() -> {
                if (!active(epoch) || !base.equals(server)) return;
                controlBusy = false; refreshSamDialog();
                if (result != null) new AlertDialog.Builder(this).setTitle("SAM control").setMessage(result).setPositiveButton("OK", null).show();
                else {
                    String toast = reportedVolume >= 0 ? "Volume " + reportedVolume + "/7"
                            : action.equals("favorite") ? "Added to Favorites" : "Command accepted";
                    android.widget.Toast.makeText(this, toast, android.widget.Toast.LENGTH_SHORT).show();
                    if ((action.equals("next") || action.equals("play") || action.equals("ignore")) && samDialog != null) samDialog.dismiss();
                }
                // Snapshots remain authoritative: never fabricate a pause or transition.
                if (poller != null && !poller.isShutdown()) poller.execute(() -> poll(epoch));
            });
        });
    }

    private void settings() {
        settingsOpen = true;
        wakeUntil = SystemClock.elapsedRealtime() + 30000;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding / 2, padding, 0);
        TextView label = new TextView(this);
        label.setText("MiSTer address (leave empty to discover automatically)");
        EditText address = new EditText(this);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(autoDiscover ? "" : server.replace("http://", ""));
        Switch standby = new Switch(this);
        standby.setText("Dim to clock after 3 minutes offline");
        standby.setChecked(prefs.getBoolean("standby", true));
        android.widget.RadioGroup layout = new android.widget.RadioGroup(this);
        android.widget.RadioButton centerLayout = new android.widget.RadioButton(this);
        centerLayout.setId(View.generateViewId()); centerLayout.setText("Cover centered · title underneath");
        android.widget.RadioButton detailLayout = new android.widget.RadioButton(this);
        detailLayout.setId(View.generateViewId()); detailLayout.setText("Cover left · game details on the right");
        layout.addView(centerLayout); layout.addView(detailLayout);
        String[] detailKeys = {"show_year", "show_genre", "show_developer", "show_description"};
        String[] detailLabels = {"Release year", "Genre", "Developer", "Game description"};
        Switch[] details = new Switch[4];
        for (int i = 0; i < details.length; i++) {
            details[i] = new Switch(this); details[i].setText(detailLabels[i]);
            details[i].setChecked(detail(detailKeys[i]));
        }
        boolean[] syncing = {false};
        Runnable syncLayout = () -> {
            syncing[0] = true;
            boolean any = false; for (Switch field : details) any |= field.isChecked();
            layout.check(any ? detailLayout.getId() : centerLayout.getId());
            syncing[0] = false;
        };
        syncLayout.run();
        for (Switch field : details) field.setOnCheckedChangeListener((button, checked) -> { if (!syncing[0]) syncLayout.run(); });
        layout.setOnCheckedChangeListener((group, selected) -> {
            if (syncing[0]) return;
            syncing[0] = true;
            for (Switch field : details) field.setChecked(selected == detailLayout.getId());
            syncing[0] = false;
        });
        TextView styleLabel = new TextView(this); styleLabel.setText("Cover style");
        android.widget.Spinner coverStyle = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> styles = new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, new String[]{"3D box art", "2D cover"});
        styles.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        coverStyle.setAdapter(styles); coverStyle.setSelection(prefs.getString("cover_style", "box3d").equals("box2d") ? 1 : 0);
        TextView ssLabel = new TextView(this);
        ssLabel.setText("ScreenScraper (optional, last cover fallback)");
        ssLabel.setPadding(0, padding / 2, 0, 0);
        String[] ssKeys = {"ss_devid", "ss_devpassword", "ss_user", "ss_password"};
        String[] ssHints = {"Developer ID", "Developer password", "ScreenScraper username", "ScreenScraper password"};
        EditText[] ssFields = new EditText[4];
        for (int i = 0; i < ssFields.length; i++) {
            ssFields[i] = new EditText(this); ssFields[i].setSingleLine(true); ssFields[i].setHint(ssHints[i]);
            ssFields[i].setInputType(InputType.TYPE_CLASS_TEXT | (i % 2 == 1 ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_NORMAL));
            ssFields[i].setText(prefs.getString(ssKeys[i], ""));
        }
        TextView help = new TextView(this);
        help.setText(connectionText + "\n" + artworkText + "\n\nExtra details use the cover-left layout. Cover styles and English descriptions download from the published MiSTer artwork packs and are cached. First use requires Internet; installed covers remain a fallback.");
        help.setPadding(0, padding / 2, 0, padding / 2);
        form.addView(label); form.addView(address); form.addView(layout);
        form.addView(styleLabel); form.addView(coverStyle);
        for (Switch field : details) form.addView(field);
        form.addView(standby);
        form.addView(ssLabel); for (EditText field : ssFields) form.addView(field);
        form.addView(help);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this); scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("MiSTer Monitor · " + VERSION).setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null)
                .setNeutralButton("Clear artwork cache", null).create();
        dialog.setOnDismissListener(d -> { settingsOpen = false; fullscreen(); });
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    String entered = address.getText().toString().trim();
                    String normalized = entered.isEmpty() ? "" : ClientPolicy.normalizeAddress(entered);
                    autoDiscover = normalized.isEmpty();
                    SharedPreferences.Editor editor = prefs.edit().putString("server", normalized).putBoolean("auto_discover", autoDiscover)
                            .putBoolean("standby", standby.isChecked()).putString("cover_style", coverStyle.getSelectedItemPosition() == 1 ? "box2d" : "box3d");
                    for (int i = 0; i < details.length; i++) editor.putBoolean(detailKeys[i], details[i].isChecked());
                    for (int i = 0; i < ssFields.length; i++) editor.putString(ssKeys[i], ssFields[i].getText().toString().trim());
                    editor.apply();
                    stopWorkers();
                    server = normalized;
                    identity = ""; sequence = -1;
                    online = false; artwork = null; gameMetadata = null; gamePath = "";
                    stats = storage = network = achievements = null;
                    core = "Connecting"; game = autoDiscover ? "Finding your MiSTer" : "Waiting for MiSTer"; rawGame = "";
                    connectionText = "Connecting…"; artworkText = "Load a game on your MiSTer";
                    lastOnline = SystemClock.elapsedRealtime();
                    dialog.dismiss();
                    startWorkers();
                } catch (Exception e) { address.setError(e.getMessage()); }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                // Invalidate in-flight cache writes before clearing.
                stopWorkers();
                File[] files = getCacheDir().listFiles();
                if (files != null) for (File f : files) if (f.getName().endsWith(".img") || f.getName().endsWith(".tmp") || f.getName().endsWith(".tsv")) f.delete();
                packCatalog = null; packCatalogSystem = ""; gameMetadata = null;
                artwork = null; artworkAttempt = 0;
                artworkText = "Looking for artwork…";
                dialog.dismiss();
                startWorkers();
            });
        });
        dialog.show();
    }

    @Override public void onBackPressed() {
        if (immersiveArtwork) { immersiveArtwork = false; dashboard.invalidate(); }
        else if (page != 0) { page = 0; dashboard.invalidate(); }
        else if (isHomeApp()) { dashboard.invalidate(); }
        else new AlertDialog.Builder(this).setMessage("Close MiSTer Monitor?")
                .setNegativeButton("Stay", null).setPositiveButton("Close", (d, w) -> finish()).show();
    }

    private boolean isHomeApp() {
        if (getIntent().hasCategory(android.content.Intent.CATEGORY_HOME)) return true;
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            android.app.role.RoleManager roles = getSystemService(android.app.role.RoleManager.class);
            return roles != null && roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME);
        }
        return false;
    }

    private void navigation() {
        String[] destinations = {"Now playing", "System", "Achievements", "Settings", "Artwork only", "Choose Home app", "Android settings", "Artwork credits", "Attract mode controls"};
        new AlertDialog.Builder(this).setItems(destinations, (dialog, which) -> {
            if (which == 8) { openSamControls(); return; }
            if (which == 7) {
                String credits;
                try (InputStream input = getResources().openRawResource(getResources().getIdentifier("artwork_credits", "raw", getPackageName()))) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buffer = new byte[2048]; int count;
                    while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
                    credits = new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                } catch (Exception error) { credits = "See ARTWORK_CREDITS.txt in the source distribution."; }
                new AlertDialog.Builder(this).setTitle("Artwork credits").setMessage(credits).setPositiveButton("Close", null).show();
                return;
            }
            if (which == 5 || which == 6) {
                startActivity(new android.content.Intent(which == 5
                        ? android.provider.Settings.ACTION_HOME_SETTINGS : android.provider.Settings.ACTION_SETTINGS));
                return;
            }
            if (which == 3) { settings(); return; }
            if (which == 4) { page = 0; immersiveArtwork = true; }
            else { page = which; immersiveArtwork = false; }
            nextDetailsAt = 0;
            if (online) requestDetails(generation);
            dashboard.invalidate();
        }).show();
    }

    private class Dashboard extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final int background = Color.rgb(12, 18, 27), panel = Color.rgb(21, 31, 44);
        private final int muted = Color.rgb(146, 164, 181), accent = Color.rgb(83, 217, 181);
        private float scale, ox, oy, artworkWidth = 360;
        private Bitmap backdropSource, backdrop, systemLogo, samLogo, misterLogo, m82Unit;
        private String logoKey = "";
        Dashboard() {
            super(MonitorActivity.this); setContentDescription("MiSTer Monitor dashboard. Tap to reveal options.");
            int resource = getResources().getIdentifier("sam_logo", "drawable", getPackageName());
            BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = 4;
            samLogo = resource == 0 ? null : BitmapFactory.decodeResource(getResources(), resource, options);
            resource = getResources().getIdentifier("mister_logo", "drawable", getPackageName());
            misterLogo = resource == 0 ? null : BitmapFactory.decodeResource(getResources(), resource);
            resource = getResources().getIdentifier("m82_unit", "drawable", getPackageName());
            m82Unit = resource == 0 ? null : BitmapFactory.decodeResource(getResources(), resource);
        }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(background);
            scale = Math.min(getWidth() / 960f, getHeight() / 480f);
            ox = (getWidth() - 960 * scale) / 2; oy = (getHeight() - 480 * scale) / 2;
            c.save(); c.translate(ox, oy); c.scale(scale, scale);
            if (dimmed) {
                text(c, new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()), 40, 240, 116, Color.WHITE, true);
                text(c, new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(new Date()), 46, 300, 26, muted, false);
                text(c, "MiSTer offline · reconnecting automatically", 46, 353, 22, accent, false);
                text(c, "Touch to wake", 46, 425, 18, muted, false);
                c.restore(); return;
            }
            if (immersiveArtwork && artwork != null) {
                drawImage(c, artwork, new RectF(0, 0, 960, 480));
                samBadge(c, false);
            } else if (page == 0) nowPlaying(c);
            else {
                text(c, page == 1 ? "System" : "Achievements", 24, 40, 26, Color.WHITE, true);
                if (page == 1) system(c); else achievements(c);
            }
            if (SystemClock.elapsedRealtime() < menuUntil || page != 0) cornerMenu(c);
            if (popupUntil > SystemClock.elapsedRealtime()) {
                box(c, 170, 70, 790, 154, accent);
                text(c, "ACHIEVEMENT UNLOCKED", 190, 99, 17, background, true);
                fitted(c, lastAchievement, 190, 134, 570, 24, background, true);
            }
            c.restore();
        }

        private void nowPlaying(Canvas c) {
            if (online && rawGame.isEmpty()) { idleScreen(c); return; }
            if (backdropSource != artwork) {
                backdropSource = artwork;
                if (backdrop != null) backdrop.recycle();
                backdrop = artwork == null ? null : blurredBackdrop(artwork);
            }
            if (backdrop != null) {
                drawCover(c, backdrop, new RectF(0, 0, 960, 480));
                paint.setColor(Color.argb(190, 0, 0, 0)); c.drawRect(0, 0, 960, 480, paint);
            }
            // The details layout has its own commercial screen (commercialDetails); the big animated SAM logo
            // is for the centred layout.
            if (detailsLayout()) {
                gameDetails(c);
                systemBadge(c, true);
                samBadge(c, true);
                if (!online) text(c, "Reconnecting…", 24, 465, 15, muted, false);
                return;
            }
            float size = 30;
            java.util.List<String> lines = titleLines(game, 840, size);
            while (size > 22 && lines.size() > 2) { size -= 1; lines = titleLines(game, 840, size); }
            int count = Math.min(3, lines.size());
            float titleHeight = count * size * 1.12f;
            float coverBottom = 480 - 24 - titleHeight - 22;
            if (commercial()) commercialLogo(c, new RectF(120, 40, 840, coverBottom - 10));
            else if (artwork != null) {
                paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN));
                drawImage(c, artwork, new RectF(180, 12, 780, coverBottom));
                paint.setXfermode(null);
            }
            else if (rawGame.isEmpty()) {
                centered(c, "Ready when you are", 480, 200, 28, Color.WHITE, false);
                centered(c, artworkBusy ? "Finding a cover…" : artworkText, 480, 236, 18, muted, false);
            } else systemPlate(c, new RectF(300, 24, 660, coverBottom));
            commercialTag(c, 24, commercial() ? 24 : 92);
            for (int i = 0; i < count; i++) {
                String line = lines.get(i);
                if (i == count - 1 && lines.size() > count) line += "…";
                centered(c, line, 480, coverBottom + 22 + size * .85f + i * size * 1.12f, size, Color.WHITE, true);
            }
            if (!commercial()) systemBadge(c, false);
            samBadge(c, false);
            if (!online) text(c, "Reconnecting…", 24, 465, 15, muted, false);
        }

        private Bitmap bigSamLogo;

        /** SAM is playing a TV commercial (SAM video mode): the big SAM logo replaces cover and console logo. */
        private boolean commercial() { return online && sam.video(); }

        /** The Super Attract Mode logo, large, with a slow pulse and a light sweeping across it. */
        private void commercialLogo(Canvas c, RectF area) {
            if (bigSamLogo == null) {
                int resource = getResources().getIdentifier("sam_logo", "drawable", getPackageName());
                BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = 2;
                bigSamLogo = resource == 0 ? null : BitmapFactory.decodeResource(getResources(), resource, options);
                if (bigSamLogo == null) return;
            }
            long t = SystemClock.elapsedRealtime();
            float pulse = 0.94f + 0.06f * (float) (0.5 + 0.5 * Math.cos((t % 3000) / 3000.0 * 2 * Math.PI));
            float factor = Math.min(area.width() / bigSamLogo.getWidth(), area.height() / bigSamLogo.getHeight()) * pulse;
            float w = bigSamLogo.getWidth() * factor, h = bigSamLogo.getHeight() * factor;
            RectF r = new RectF(area.centerX() - w / 2, area.centerY() - h / 2, area.centerX() + w / 2, area.centerY() + h / 2);
            int layer = c.saveLayer(r, null);
            paint.setColor(Color.WHITE);
            c.drawBitmap(bigSamLogo, null, r, paint);
            // A light band crosses the logo in 1.4 s, then rests until the next 4 s cycle.
            float phase = (t % 4000) / 1400f;
            if (phase < 1) {
                float x = r.left - 0.25f * r.width() + phase * 1.5f * r.width();
                paint.setShader(new android.graphics.LinearGradient(x - 70, r.top, x + 70, r.bottom,
                        new int[]{Color.TRANSPARENT, Color.argb(170, 255, 255, 255), Color.TRANSPARENT}, null,
                        android.graphics.Shader.TileMode.CLAMP));
                paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP));
                c.drawRect(r, paint);
                paint.setShader(null); paint.setXfermode(null);
            }
            c.restoreToCount(layer);
            postInvalidateDelayed(33);
        }

        /** Shown while the MiSTer sits in its menu: clock and date, the last game played, MiSTer status. */
        private void idleScreen(Canvas c) {
            Date now = new Date();
            // MiSTer FPGA logo top-left, then the clock and date under it.
            if (misterLogo != null) {
                float h = 120, w = h * misterLogo.getWidth() / misterLogo.getHeight();
                paint.setColor(Color.WHITE);
                c.drawBitmap(misterLogo, null, new RectF(40, 40, 40 + w, 40 + h), paint);
            } else text(c, "MiSTer", 40, 130, 72, Color.WHITE, true);
            text(c, new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), 42, 278, 84, Color.WHITE, true);
            text(c, new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now), 46, 322, 24, muted, false);
            text(c, "In the menu", 46, 364, 20, accent, false);
            java.util.List<String> status = new java.util.ArrayList<>();
            if (stats != null) {
                long seconds = stats.optLong("uptime_seconds");
                status.add(String.format(Locale.US, "Up %dh %02dm", seconds / 3600, seconds / 60 % 60));
            }
            JSONObject sd = storage == null ? null : storage.optJSONObject("sd_card");
            if (sd != null) status.add(String.format(Locale.US, "SD %.0f GB free", sd.optDouble("free_gb")));
            if (network != null && !network.optString("ip_address").isEmpty()) status.add(network.optString("ip_address"));
            if (!status.isEmpty()) fitted(c, android.text.TextUtils.join("  ·  ", status), 46, 440, 420, 18, muted, false);
            if (lastGame.isEmpty()) return;
            // Right side: what was played last, so the screen still shows something of the session.
            text(c, "LAST PLAYED", 540, 58, 15, muted, true);
            RectF cover = new RectF(540, 76, 916, 356);
            if (lastArtwork != null) {
                float factor = Math.min(cover.width() / lastArtwork.getWidth(), cover.height() / lastArtwork.getHeight());
                float w = lastArtwork.getWidth() * factor, h = lastArtwork.getHeight() * factor;
                paint.setColor(Color.WHITE);
                c.drawBitmap(lastArtwork, null, new RectF(cover.left, cover.top, cover.left + w, cover.top + h), paint);
                cover.bottom = cover.top + h;
            } else cover.bottom = cover.top;
            fitted(c, lastGame, 540, cover.bottom + 40, 376, 24, Color.WHITE, true);
            fitted(c, lastSystem, 540, cover.bottom + 70, 376, 18, muted, false);
        }

        /** Top edge of the drawn cover (or plate) in the detailed layout; title and console logo align to it. */
        private float coverTop = 34;
        /** Left edge of the details text column: 451, or further right when a wide cover needs the room. */
        private float textLeft = 451;
        /** Right edge of the drawn cover (or plate); the SAM timer right-aligns to it. */
        private float coverRight = 414;

        /** Where the console logo sits in the detailed layout; it is always shown, even beside the no-cover plate. */
        private RectF consoleLogoRect() {
            loadSystemLogo();
            // Bottom-right corner, vertically centred on SAM_ROW_Y and spaced 32 px after the
            // SAM buttons (matching the gaps between button sections).
            float right = 922, maxW = 204f, maxH = 41f;
            float slotLeft = right - maxW;
            if (samRowShown()) {
                RectF[] buttons = samButtonRects(true);
                float minLeft = buttons[buttons.length - 1].right + 22;
                if (slotLeft < minLeft) {
                    slotLeft = minLeft;
                    maxW = Math.max(100f, right - slotLeft);
                }
            }
            float slotCenterX = (slotLeft + right) / 2f;
            if (systemLogo == null) {
                paint.setTextSize(22); paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                float w = Math.min(maxW, paint.measureText(core));
                return new RectF(slotCenterX - w / 2f, SAM_ROW_Y - 13, slotCenterX + w / 2f, SAM_ROW_Y + 13);
            }
            float factor = Math.min(maxW / systemLogo.getWidth(), maxH / systemLogo.getHeight());
            float w = systemLogo.getWidth() * factor, h = systemLogo.getHeight() * factor;
            return new RectF(slotCenterX - w / 2f, SAM_ROW_Y - h / 2f, slotCenterX + w / 2f, SAM_ROW_Y + h / 2f);
        }

        /** Title lines that stay clear of the console logo beside them, then use the full column. */
        private java.util.List<String> titleLinesAround(String value, float size, float baseline, RectF avoid) {
            paint.setTextSize(size); paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            java.util.List<String> lines = new java.util.ArrayList<>();
            String remaining = value.trim();
            float y = baseline;
            while (!remaining.isEmpty()) {
                float width = titleWidth(y, size, avoid);
                int end = paint.breakText(remaining, true, width, null);
                if (end <= 0) break;
                if (end < remaining.length()) { int space = remaining.lastIndexOf(' ', end); if (space > 0) end = space; }
                lines.add(remaining.substring(0, end));
                remaining = remaining.substring(end).trim();
                y += size * 1.2f;
            }
            return lines;
        }

        private float titleWidth(float baseline, float size, RectF avoid) {
            return avoid != null && baseline - size < avoid.bottom ? Math.max(140, avoid.left - 18 - textLeft) : 911 - textLeft;
        }

        /** A TV commercial between games: the SAM logo instead of the H264 plate, and the ad's title. */
        private void commercialDetails(Canvas c) {
            textLeft = 451; coverTop = 34; coverRight = 414;
            RectF area = new RectF(12, 34, 414, 408);
            paint.setColor(panel); c.drawRoundRect(area, 18, 18, paint);
            if (samLogo != null) drawImage(c, samLogo, new RectF(area.left + 48, area.top + 60, area.right - 48, area.bottom - 90));
            centered(c, "TV commercial", area.centerX(), area.bottom - 44, 20, muted, false);
            commercialTag(c, textLeft, 34);
            String title = sam.commercialTitle.isEmpty() ? game : sam.commercialTitle;
            float y = 34 + 44 + 0.72f * 28;
            java.util.List<String> lines = titleLinesAround(title, 28, y, null);
            int count = Math.min(3, lines.size());
            for (int i = 0; i < count; i++) {
                fitted(c, lines.get(i) + (i == count - 1 && lines.size() > count ? "…" : ""), textLeft, y, titleWidth(y, 28, null), 28, Color.WHITE, true);
                y += 28 * 1.2f;
            }
            if (!sam.commercialSystem.isEmpty()) text(c, sam.commercialSystem, textLeft, y + 14, 20, muted, false);
        }

        /** NES red, for the M82 kiosk's lit slot. */
        private final int m82Red = Color.rgb(228, 0, 43);

        /** Between M82 games the kiosk's own menu ROM runs: show the lineup with the next game lit instead. */
        private void m82Lineup(Canvas c) {
            textLeft = 451; coverTop = 34; coverRight = 414;
            RectF area = new RectF(12, 34, 414, 408);
            paint.setColor(panel); c.drawRoundRect(area, 18, 18, paint);
            boolean photoShown = m82Unit != null;
            if (photoShown) {
                // "Nintendo M82" heading, then the unit itself (cut out, transparent) and the next game.
                paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD)); paint.setTextSize(30);
                float word = paint.measureText("Nintendo "), whole = word + paint.measureText("M82");
                float x = area.centerX() - whole / 2, y = area.top + 46;
                text(c, "Nintendo ", x, y, 30, Color.WHITE, true);
                text(c, "M82", x + word, y, 30, m82Red, true);
                float width = area.width() - 80, height = width * m82Unit.getHeight() / m82Unit.getWidth();
                RectF photo = new RectF(area.centerX() - width / 2, area.top + 66, area.centerX() + width / 2, area.top + 66 + height);
                paint.setFilterBitmap(true); paint.setColor(Color.WHITE); c.drawBitmap(m82Unit, null, photo, paint);
                if (sam.m82Slot >= 0) {
                    centered(c, "Up next", area.centerX(), photo.bottom + 32, 17, muted, false);
                    m82NextName(c, area, photo.bottom + 68);
                }
            } else {
                centered(c, "M82", area.centerX(), area.top + 150, 112, m82Red, true);
                centered(c, "Game Selectable", area.centerX(), area.top + 192, 20, muted, false);
                centered(c, "Working Product Display", area.centerX(), area.top + 218, 20, muted, false);
            }
            if (!photoShown && sam.m82Slot >= 0) {
                centered(c, "Up next", area.centerX(), area.bottom - 68, 17, muted, false);
                m82NextName(c, area, area.bottom - 32);
            }
            float row = 29.5f, y = 34 + 18;
            for (int i = 0; i < sam.m82Slots.length; i++, y += row) {
                boolean lit = i == sam.m82Slot;
                RectF pill = new RectF(textLeft, y - 19, textLeft + 34, y + 5);
                paint.setColor(lit ? m82Red : panel); c.drawRoundRect(pill, 6, 6, paint);
                centered(c, String.valueOf(i + 1), pill.centerX(), y - 1, 15, lit ? Color.WHITE : muted, true);
                fitted(c, sam.m82Slots[i], textLeft + 48, y, 911 - textLeft - 48, 20, lit ? Color.WHITE : Color.rgb(205, 214, 224), lit);
            }
        }

        /** The next M82 game's name, bold and shrunk to fit the panel. */
        private void m82NextName(Canvas c, RectF area, float y) {
            String next = sam.m82Slots[sam.m82Slot];
            paint.setTextSize(28); paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            while (paint.getTextSize() > 16 && paint.measureText(next) > area.width() - 40) paint.setTextSize(paint.getTextSize() - 1);
            centered(c, next, area.centerX(), y, paint.getTextSize(), Color.WHITE, true);
        }

        /** The M82 front panel's 12 slot lights, after the SAM buttons; the playing slot is lit. */
        private void m82Slots(Canvas c) {
            RectF[] buttons = samButtonRects(true);
            float left = buttons[buttons.length - 1].right + 26, right = consoleLogoRect().left - 22;
            int n = sam.m82Slots.length;
            float gap = 4, cell = Math.min(26, (right - left - gap * (n - 1)) / n);
            if (cell < 14) return;
            for (int i = 0; i < n; i++) {
                boolean lit = i == sam.m82Slot;
                float x = left + i * (cell + gap);
                RectF light = new RectF(x, SAM_ROW_Y - 15, x + cell, SAM_ROW_Y + 15);
                paint.setColor(lit ? m82Red : Color.rgb(31, 46, 64)); c.drawRoundRect(light, 5, 5, paint);
                centered(c, String.valueOf(i + 1), light.centerX(), SAM_ROW_Y + 5, cell < 22 ? 11 : 13, lit ? Color.WHITE : muted, true);
            }
        }

        private void gameDetails(Canvas c) {
            if (online && sam.video() && !sam.commercialPath.isEmpty()) { commercialDetails(c); return; }
            if (online && sam.m82() && sam.m82Kiosk) { m82Lineup(c); return; }
            coverTop = 34; textLeft = 451; coverRight = 414;
            if (artwork != null) {
                // Every cover fits the same column, so wide boxes (N64, SNES, ...) take its full width at
                // a lower height and the text column keeps one position and size for every game.
                RectF area = new RectF(12, 34, 414, samRowShown() ? 408 : 446);
                float factor = Math.min(area.width() / artwork.getWidth(), area.height() / artwork.getHeight());
                coverTop = area.centerY() - artwork.getHeight() * factor / 2;
                coverRight = area.centerX() + artwork.getWidth() * factor / 2;
                paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SCREEN));
                drawImage(c, artwork, area);
                paint.setXfermode(null);
            } else if (rawGame.isEmpty()) {
                centered(c, "Ready when you are", 213, 235, 22, muted, false);
                return;
            } else systemPlate(c, new RectF(12, 34, 414, samRowShown() ? 408 : 446));
            // The text column always starts at the top of the page, whatever the cover's shape, so the
            // title and description get the full height instead of following a short, wide box down.
            float top = 34;
            commercialTag(c, textLeft, top);
            String title = game;
            RectF logo = null; // the console logo now sits in the bottom row, so the title uses the full width
            float size = 28;
            // The title's cap height sits at the top of the column (below the tag during commercials).
            float first = (online && sam.video() ? top + 44 : top) + 0.72f * size;
            java.util.List<String> lines = titleLinesAround(title, size, first, logo);
            while (size > 20 && lines.size() > 3) {
                size--; first = (online && sam.video() ? top + 44 : top) + 0.72f * size;
                lines = titleLinesAround(title, size, first, logo);
            }
            int count = Math.min(4, lines.size());
            float y = first;
            for (int i = 0; i < count; i++) {
                fitted(c, lines.get(i) + (i == count - 1 && lines.size() > count ? "…" : ""), textLeft, y, titleWidth(y, size, logo), size, Color.WHITE, true);
                y += size * 1.2f;
            }
            float bottom = 398; // leaves clear space above the bottom logo row
            if (gameMetadata == null) {
                if (logo != null) y = Math.max(y, logo.bottom + size * 0.9f);
                y += 20;
                String region = ClientPolicy.regionTag(rawGame);
                if (!region.isEmpty()) {
                    paint.setTextSize(16); paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                    float w = paint.measureText(region) + 22;
                    paint.setColor(Color.rgb(31, 46, 64)); c.drawRoundRect(new RectF(textLeft, y - 20, textLeft + w, y + 10), 6, 6, paint);
                    text(c, region, textLeft + 11, y + 1, 16, muted, false);
                    y += 46;
                }
                // Systems without a published pack (DOS, computers) have no details to find: say so plainly.
                boolean packed = !PackCatalog.system(core).isEmpty();
                String note = artworkBusy ? "Loading game details…"
                        : packed ? "No metadata match in the published pack." : "No game details for " + core + " yet.";
                wrapped(c, note, textLeft, y, 911 - textLeft, 19, 27, 3, muted, false);
                return;
            }
            // Year, genre and developer read as one line under the title, beside the console logo.
            java.util.List<String> facts = new java.util.ArrayList<>();
            String genre = gameMetadata.genre.equalsIgnoreCase("Role Playing Game") ? "Role-playing" : gameMetadata.genre;
            if (detail("show_year") && !gameMetadata.year.isEmpty()) facts.add(gameMetadata.year);
            if (detail("show_genre") && !genre.isEmpty()) facts.add(genre);
            if (detail("show_developer") && !gameMetadata.developer.isEmpty()) facts.add(gameMetadata.developer);
            if (!facts.isEmpty()) {
                y += 8;
                String remaining = android.text.TextUtils.join("  ·  ", facts);
                paint.setTextSize(20); paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                for (int line = 0; line < 2 && !remaining.isEmpty(); line++) {
                    float width = titleWidth(y, 20, logo);
                    int end = paint.breakText(remaining, true, width, null);
                    if (end <= 0) break;
                    if (end < remaining.length() && line == 0) {
                        int dot = remaining.lastIndexOf("  ·  ", end);
                        int space = remaining.lastIndexOf(' ', end);
                        end = dot > 0 ? dot : space > 0 ? space : end;
                    }
                    if (line == 1) fitted(c, remaining, textLeft, y, width, 20, muted, false);
                    else text(c, remaining.substring(0, end), textLeft, y, 20, muted, false);
                    remaining = remaining.substring(Math.min(end, remaining.length())).trim();
                    if (remaining.startsWith("·")) remaining = remaining.substring(1).trim();
                    y += 27;
                    paint.setTextSize(20); paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                }
            }
            if (logo != null) y = Math.max(y, logo.bottom + 22);
            y += 18;
            if (detail("show_description")) {
                String description = gameMetadata.description.isEmpty() ? "No English description in this pack." : gameMetadata.description;
                int maxLines = Math.max(0, (int) ((bottom - y) / 27) + 1);
                wrapped(c, description, textLeft, y, 911 - textLeft, 19, 27, maxLines, Color.rgb(219, 219, 225), false);
            }
        }

        private Bitmap blurredBackdrop(Bitmap source) {
            // A small cached blur keeps the always-on renderer inexpensive on the Echo Show.
            Bitmap small = Bitmap.createBitmap(96, 48, Bitmap.Config.ARGB_8888);
            drawCover(new Canvas(small), source, new RectF(0, 0, 96, 48));
            int[] input = new int[96 * 48], output = new int[input.length];
            small.getPixels(input, 0, 96, 0, 0, 96, 48);
            for (int pass = 0; pass < 3; pass++) {
                for (int y = 0; y < 48; y++) for (int x = 0; x < 96; x++) {
                    int r = 0, g = 0, b = 0, n = 0;
                    for (int yy = Math.max(0, y - 2); yy <= Math.min(47, y + 2); yy++)
                        for (int xx = Math.max(0, x - 2); xx <= Math.min(95, x + 2); xx++) {
                            int pixel = input[yy * 96 + xx];
                            r += Color.red(pixel); g += Color.green(pixel); b += Color.blue(pixel); n++;
                        }
                    output[y * 96 + x] = Color.rgb(r / n, g / n, b / n);
                }
                int[] swap = input; input = output; output = swap;
            }
            small.setPixels(input, 0, 96, 0, 0, 96, 48);
            return small;
        }

        private void loadSystemLogo() {
            // Try the server's friendly name first ("Neo-Geo CD" is more specific than its core "NEOGEO"),
            // then the raw core name (e.g. tgfx16).
            String key = ClientPolicy.systemLogo(core);
            if (online && sam.video() && !sam.commercialSystem.isEmpty()) key = ClientPolicy.systemLogo(sam.commercialSystem);
            else if (getResources().getIdentifier("system_" + key, "drawable", getPackageName()) == 0)
                key = ClientPolicy.systemLogo(systemName.isEmpty() ? core : systemName);
            if (!key.equals(logoKey)) {
                logoKey = key;
                if (systemLogo != null) systemLogo.recycle();
                int resource = getResources().getIdentifier("system_" + key, "drawable", getPackageName());
                systemLogo = resource == 0 ? null : BitmapFactory.decodeResource(getResources(), resource);
            }
        }

        private void systemBadge(Canvas c, boolean details) {
            loadSystemLogo();
            if (details) {
                // Top-right corner of the details column; skipped when the no-cover plate already shows the logo.
                RectF area = consoleLogoRect();
                if (area == null) return;
                if (systemLogo != null) { paint.setColor(Color.WHITE); c.drawBitmap(systemLogo, null, area, paint); }
                else if (!(online && sam.video())) fitted(c, core, area.left, area.top + 20, area.width(), 22, muted, true);
                return;
            }
            RectF area = new RectF(24, 19, 197, 77);
            if (systemLogo != null) drawImage(c, systemLogo, area);
            else fitted(c, core, area.left, area.centerY() + 7, area.width(), 22, muted, true);
        }

        /** The detailed layout reserves a bottom strip in the text column while SAM runs. */
        private boolean samStrip() { return false; } // SAM now sits in the bottom-right corner, not a strip

        /** Where the Super Attract Mode logo sits; also the base of its touch target. */
        private String samTimerText(long now) {
            long seconds = sam.remainingSeconds(now);
            return sam.paused ? "Paused" : String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
        }

        /** Width of the bottom-row timer, measured with zeros so the row does not shift as digits change. */
        private float samTimerWidth(long now) {
            if (!sam.hasCountdown() && !sam.paused) return 0;
            paint.setTextSize(30); paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            return paint.measureText(samTimerText(now).replaceAll("[0-9]", "0"));
        }

        /** Centre line of the details layout's bottom row: SAM logo, buttons and timer, then the console logo. */
        private static final float SAM_ROW_Y = 446;
        /** Row order trial: false = logo, buttons, timer; true = logo, timer, buttons. */
        private static final boolean SAM_TIMER_FIRST = true;

        private boolean samRowShown() { return online && sam.active && detailsLayout(); }

        /** Left edge of the bottom-row timer in the details layout. */
        private float samRowTimerX() {
            RectF logo = samLogoRect(true);
            return SAM_TIMER_FIRST ? logo.right + 18 : samButtonRects(true)[samButtonRects(true).length - 1].right + 26;
        }

        private RectF samLogoRect(boolean details) {
            if (details) {
                // Bottom row, lifted 10 px off the bar: the SAM logo starts at the text column's left edge;
                // the timer sits just before it, at the end of the countdown bar.
                return new RectF(12, SAM_ROW_Y - 22, 130, SAM_ROW_Y + 23);
            }
            float right = SystemClock.elapsedRealtime() < menuUntil ? 884 : 936;
            return new RectF(right - 152, 14, right, 72);
        }

        private void samBadge(Canvas c, boolean details) {
            if (!online || !sam.active) return;
            long now = SystemClock.elapsedRealtime();
            RectF logo = samLogoRect(details);
            if (samLogo != null) drawImage(c, samLogo, logo);
            else centered(c, "SAM", logo.centerX(), logo.centerY() + 10, 24, Color.WHITE, true);
            if (!details && (sam.hasCountdown() || sam.paused)) {
                long seconds = sam.remainingSeconds(now);
                String timer = sam.paused ? "Paused" : String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
                centered(c, timer, logo.centerX(), logo.bottom + 34, sam.paused ? 22 : 30, Color.WHITE, true);
            }
            // The countdown is a bar along the bottom edge; in the detailed layout it runs under the cover
            // and stops before the SAM logo, with the timer just after the logo.
            // In the detailed layout the bar runs under the cover only.
            float start = 0, end = details ? textLeft - 16 : 960;
            if (details && (sam.hasCountdown() || sam.paused)) {
                long seconds = sam.remainingSeconds(now);
                String timer = sam.paused ? "Paused" : String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
                int color = !sam.paused && seconds <= 10 ? accent : Color.WHITE;
                // At the end of the green bar, right-aligned with the cover's right edge and sitting on the
                // bottom edge together with the bar.
                // Same height as the buttons, its digits centred on the row.
                text(c, timer, samRowTimerX(), SAM_ROW_Y + 11, 30, color, true);
            }
            float progress = sam.paused ? -1 : sam.progress(now);
            if (progress >= 0 && !details) {
                paint.setColor(Color.rgb(31, 46, 64)); c.drawRect(start, 474, end, 480, paint);
                paint.setColor(sam.video() ? Color.rgb(216, 90, 48) : accent); c.drawRect(start, 474, start + (end - start) * progress, 480, paint);
            }
            samButtons(c, details);
            if (details && sam.m82()) m82Slots(c);
        }

        /** Three button sections, left to right: game controls (back, pause/resume, skip), volume (-, mute/unmute, +), list actions (favorite, ignore). */
        private String[] samButtonActions() {
            return new String[]{"prev", sam.paused ? "resume" : "pause", "next", "volume_down", sam.muted ? "unmute" : "mute", "volume_up", "favorite", "ignore"};
        }

        /** Round 44 px buttons in three spaced sections: in the details layout's bottom row, else under the SAM timer. */
        private RectF[] samButtonRects(boolean details) {
            RectF logo = samLogoRect(details);
            float size = 44, step = 52, sectionGap = 24;
            int count = samButtonActions().length;
            float[] offsets = new float[count];
            float cursor = 0;
            for (int i = 0; i < count; i++) {
                if (i == 3 || i == 6) cursor += sectionGap;
                offsets[i] = cursor;
                cursor += step;
            }
            float span = offsets[count - 1];
            float timerW = details && SAM_TIMER_FIRST ? samTimerWidth(SystemClock.elapsedRealtime()) : 0;
            float first = !details ? Math.min(logo.centerX() - span / 2f, 936 - size / 2 - span)
                    : SAM_TIMER_FIRST ? logo.right + (timerW > 0 ? 18 + timerW + 20 : 22) + size / 2
                    : logo.right + 22 + size / 2;
            float centerY = details ? logo.centerY() : logo.bottom + 84;
            RectF[] rects = new RectF[count];
            for (int i = 0; i < count; i++) {
                float x = first + offsets[i];
                rects[i] = new RectF(x - size / 2, centerY - size / 2, x + size / 2, centerY + size / 2);
            }
            return rects;
        }

        private void samButtons(Canvas c, boolean details) {
            RectF[] rects = samButtonRects(details);
            String[] actions = samButtonActions();
            for (int i = 0; i < actions.length; i++) {
                boolean enabled = samAllows(actions[i])
                        && !(sam.video() && (actions[i].equals("ignore") || actions[i].equals("favorite")))
                        && !(sam.volume == 0 && actions[i].equals("volume_down"))
                        && !(sam.volume == 7 && actions[i].equals("volume_up"));
                RectF r = rects[i];
                paint.setColor(Color.argb(enabled ? 200 : 120, 21, 31, 44));
                c.drawOval(r, paint);
                paint.setColor(enabled ? Color.WHITE : Color.argb(90, 255, 255, 255));
                float cx = r.centerX(), cy = r.centerY();
                android.graphics.Path p = new android.graphics.Path();
                switch (actions[i]) {
                    case "prev": // bar + left-pointing triangle
                        c.drawRect(cx - 10, cy - 9, cx - 7, cy + 9, paint);
                        p.moveTo(cx + 9, cy - 9); p.lineTo(cx - 6, cy); p.lineTo(cx + 9, cy + 9); break;
                    case "next": // right-pointing triangle + bar
                        p.moveTo(cx - 9, cy - 9); p.lineTo(cx + 6, cy); p.lineTo(cx - 9, cy + 9);
                        c.drawRect(cx + 7, cy - 9, cx + 10, cy + 9, paint); break;
                    case "volume_down": // minus bar
                        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3f); paint.setStrokeCap(Paint.Cap.ROUND);
                        c.drawLine(cx - 8, cy, cx + 8, cy, paint);
                        paint.setStyle(Paint.Style.FILL); break;
                    case "volume_up": // plus sign
                        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3f); paint.setStrokeCap(Paint.Cap.ROUND);
                        c.drawLine(cx - 8, cy, cx + 8, cy, paint); c.drawLine(cx, cy - 8, cx, cy + 8, paint);
                        paint.setStyle(Paint.Style.FILL); break;
                    case "mute": case "unmute": { // speaker, with sound waves or a cross when muted
                        p.moveTo(cx - 12, cy - 4); p.lineTo(cx - 7, cy - 4); p.lineTo(cx, cy - 10); p.lineTo(cx, cy + 10);
                        p.lineTo(cx - 7, cy + 4); p.lineTo(cx - 12, cy + 4);
                        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f); paint.setStrokeCap(Paint.Cap.ROUND);
                        if (actions[i].equals("unmute")) {
                            c.drawLine(cx + 4, cy - 5, cx + 12, cy + 5, paint); c.drawLine(cx + 12, cy - 5, cx + 4, cy + 5, paint);
                        } else {
                            c.drawArc(new RectF(cx - 4, cy - 6, cx + 6, cy + 6), -55, 110, false, paint);
                            c.drawArc(new RectF(cx - 7, cy - 11, cx + 11, cy + 11), -55, 110, false, paint);
                        }
                        paint.setStyle(Paint.Style.FILL); break;
                    }
                    case "favorite": // five-point star
                        for (int k = 0; k < 10; k++) {
                            double angle = Math.toRadians(-90 + k * 36);
                            float rad = (k % 2 == 0) ? 11f : 4.6f;
                            float sx = cx + (float) (Math.cos(angle) * rad), sy = cy + (float) (Math.sin(angle) * rad);
                            if (k == 0) p.moveTo(sx, sy); else p.lineTo(sx, sy);
                        }
                        break;
                    case "ignore": // "no entry": a circle with a slash
                        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f); paint.setStrokeCap(Paint.Cap.ROUND);
                        c.drawCircle(cx, cy, 9.5f, paint); c.drawLine(cx - 6.5f, cy + 6.5f, cx + 6.5f, cy - 6.5f, paint);
                        paint.setStyle(Paint.Style.FILL); break;
                    case "pause": // two bars
                        c.drawRect(cx - 8, cy - 9, cx - 3, cy + 9, paint);
                        c.drawRect(cx + 3, cy - 9, cx + 8, cy + 9, paint); break;
                    default: // resume: play triangle
                        p.moveTo(cx - 6, cy - 10); p.lineTo(cx + 10, cy); p.lineTo(cx - 6, cy + 10);
                }
                p.close(); c.drawPath(p, paint);
            }
        }

        /** The SAM button under (x, y), with a few pixels of extra touch area, or -1. */
        private int samButtonAt(float x, float y, boolean details) {
            RectF[] rects = samButtonRects(details);
            for (int i = 0; i < rects.length; i++)
                if (x >= rects[i].left - 3 && x <= rects[i].right + 3 && y >= rects[i].top - 8 && y <= rects[i].bottom + 8) return i;
            return -1;
        }

        /** Marks SAM's TV-commercial playback (SAM video mode). */
        private void commercialTag(Canvas c, float x, float top) {
            if (!online || !sam.video()) return;
            paint.setTextSize(15); paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            String label = "TV COMMERCIAL";
            float w = paint.measureText(label) + 24;
            paint.setColor(Color.rgb(216, 90, 48)); c.drawRoundRect(new RectF(x, top, x + w, top + 28), 6, 6, paint);
            text(c, label, x + 12, top + 20, 15, Color.rgb(74, 27, 12), true);
        }

        /** Stands in for a missing cover: the system name, large, on a tinted panel. */
        private void systemPlate(Canvas c, RectF area) {
            String name = core.isEmpty() || core.equals("Connecting") ? systemName : core;
            int[] tints = {Color.rgb(60, 52, 137), Color.rgb(8, 80, 65), Color.rgb(113, 43, 19), Color.rgb(12, 68, 124), Color.rgb(114, 36, 62), Color.rgb(99, 56, 6)};
            paint.setColor(tints[Math.abs(name.toLowerCase(Locale.ROOT).hashCode() % tints.length)]);
            c.drawRoundRect(area, 18, 18, paint);
            String status = artworkBusy ? "Finding a cover…" : "No cover found";
            loadSystemLogo();
            if (systemLogo != null) {
                // The system's own logo, when bundled, replaces the typed name.
                float h = Math.min(area.height() * .42f, 170), w = area.width() - 56;
                drawImage(c, systemLogo, new RectF(area.centerX() - w / 2, area.centerY() - h / 2 - 16,
                        area.centerX() + w / 2, area.centerY() + h / 2 - 16));
                centered(c, status, area.centerX(), area.centerY() + h / 2 + 30, 17, Color.argb(180, 255, 255, 255), false);
                return;
            }
            String[] lines = ClientPolicy.plateLines(name);
            float width = area.width() - 40, size = 76;
            paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            paint.setTextSize(size);
            while (size > 26 && paint.measureText(lines[1]) > width) { size -= 2; paint.setTextSize(size); }
            float middle = area.centerY() + size * .3f;
            if (!lines[0].isEmpty()) centered(c, lines[0], area.centerX(), middle - size * .9f, 18, Color.argb(200, 255, 255, 255), true);
            if (paint.measureText(lines[1]) > width) fitted(c, lines[1], area.left + 20, middle, width, size, Color.WHITE, true);
            else centered(c, lines[1], area.centerX(), middle, size, Color.WHITE, true);
            centered(c, status, area.centerX(), middle + 44, 17, Color.argb(180, 255, 255, 255), false);
        }

        private void cornerMenu(Canvas c) {
            box(c, 900, 14, 946, 60, Color.argb(210, 21, 31, 44));
            paint.setColor(Color.WHITE);
            c.drawCircle(923, 27, 2, paint);
            c.drawCircle(923, 37, 2, paint);
            c.drawCircle(923, 47, 2, paint);
        }

        private java.util.List<String> titleLines(String value, float width, float size) {
            paint.setTextSize(size); paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            java.util.List<String> lines = new java.util.ArrayList<>();
            String remaining = value;
            while (!remaining.isEmpty()) {
                int end = paint.breakText(remaining, true, width, null);
                if (end <= 0) break;
                if (end < remaining.length()) {
                    int space = remaining.lastIndexOf(' ', end);
                    if (space > 0) end = space;
                }
                lines.add(remaining.substring(0, end));
                remaining = remaining.substring(end).trim();
            }
            return lines;
        }

        private void largeTitle(Canvas c, String value, float x, float width) {
            float size = 84;
            java.util.List<String> lines = titleLines(value, width, size);
            while (size > 28 && (lines.size() > 5 || lines.size() * size * 1.12f > 310)) {
                size -= 2;
                lines = titleLines(value, width, size);
            }
            int count = Math.min(8, lines.size());
            float height = count * size * 1.12f;
            float baseline = 232 - height / 2 + size * 0.85f;
            for (int i = 0; i < count; i++) {
                String line = i == count - 1 && lines.size() > count ? lines.get(i) + "…" : lines.get(i);
                fitted(c, line, x, baseline + i * size * 1.12f, width, size, Color.WHITE, true);
            }
        }

        private void drawCover(Canvas c, Bitmap bitmap, RectF area) {
            float factor = Math.max(area.width() / bitmap.getWidth(), area.height() / bitmap.getHeight());
            float w = bitmap.getWidth() * factor, h = bitmap.getHeight() * factor;
            RectF target = new RectF(area.centerX() - w / 2, area.centerY() - h / 2,
                    area.centerX() + w / 2, area.centerY() + h / 2);
            c.save(); c.clipRect(area);
            paint.setColor(Color.WHITE); c.drawBitmap(bitmap, null, target, paint);
            c.restore();
        }

        private void system(Canvas c) {
            card(c, 24, "CPU", stats == null ? "—" : percent(stats.optDouble("cpu_usage")), "MiSTer processor usage");
            card(c, 334, "MEMORY", stats == null ? "—" : percent(stats.optDouble("memory_usage")), "MiSTer memory usage");
            JSONObject sd = storage == null ? null : storage.optJSONObject("sd_card");
            card(c, 644, "SD FREE", sd == null ? "—" : String.format(Locale.US, "%.1f GB", sd.optDouble("free_gb")), "SD card space remaining");
            box(c, 24, 239, 936, 388, panel);
            long seconds = stats == null ? 0 : stats.optLong("uptime_seconds");
            text(c, "Uptime", 44, 277, 18, muted, false);
            text(c, stats == null ? "Waiting for stats" : String.format(Locale.US, "%dh %02dm", seconds / 3600, seconds / 60 % 60), 190, 277, 21, Color.WHITE, true);
            text(c, "Network", 44, 318, 18, muted, false);
            fitted(c, network == null ? "Waiting for stats" : network.optString("interface") + " · " + network.optString("ip_address"), 190, 318, 650, 21, Color.WHITE, false);
            fitted(c, online ? "Updates every 10 seconds" : "Connection lost · values may be stale", 44, 366, 840, 17, online ? accent : muted, false);
        }

        private void achievements(Canvas c) {
            box(c, 24, 76, 936, 388, panel);
            text(c, "RETROACHIEVEMENTS", 48, 116, 18, accent, true);
            if (achievements == null) {
                text(c, "Waiting for achievement data", 48, 187, 31, Color.WHITE, true);
                text(c, "Load a game and allow a few seconds to connect.", 48, 241, 22, muted, false);
                return;
            }
            if (!achievements.optBoolean("enabled")) {
                text(c, "RetroAchievements is not configured", 48, 185, 30, Color.WHITE, true);
                wrapped(c, "Add your RA username and Web API key to ra_credentials.ini on the MiSTer. Artwork and system stats work without it.", 48, 241, 825, 23, 34, 3, muted, false);
                return;
            }
            if (!achievements.optBoolean("game_matched")) {
                text(c, "No matched achievement set yet", 48, 185, 31, Color.WHITE, true);
                wrapped(c, "This game may have no supported set, or the server may still be matching it.", 48, 241, 825, 23, 34, 2, muted, false);
                return;
            }
            int total = achievements.optInt("total"), unlocked = achievements.optInt("unlocked");
            fitted(c, achievements.optString("game_title", game), 48, 163, 825, 26, Color.WHITE, true);
            text(c, unlocked + " / " + total, 48, 226, 42, Color.WHITE, true);
            text(c, achievements.optInt("points_earned") + " points", 380, 222, 26, muted, false);
            box(c, 48, 252, 906, 268, background);
            if (total > 0) box(c, 48, 252, 48 + 858 * Math.min(1f, unlocked / (float) total), 268, accent);
            String mode = achievements.optBoolean("unlocks_tracked") ? "Live achievement tracking" : "View-only progress · RA cores are needed to earn unlocks";
            fitted(c, mode, 48, 311, 825, 20, accent, false);
            fitted(c, "Hardcore: " + achievements.optInt("unlocked_hardcore") + " unlocked", 48, 357, 825, 19, muted, false);
        }

        private String percent(double value) { return String.format(Locale.US, "%.0f%%", value); }
        private void card(Canvas c, float x, String label, String value, String note) {
            box(c, x, 76, x + 292, 221, panel);
            text(c, label, x + 20, 108, 17, accent, true);
            fitted(c, value, x + 20, 164, 252, 40, Color.WHITE, true);
            fitted(c, note, x + 20, 200, 252, 17, muted, false);
        }
        private void box(Canvas c, float x1, float y1, float x2, float y2, int color) {
            paint.setColor(color); c.drawRoundRect(new RectF(x1, y1, x2, y2), 14, 14, paint);
        }
        private void text(Canvas c, String value, float x, float y, float size, int color, boolean bold) {
            paint.setColor(color); paint.setTextSize(size);
            paint.setTypeface(bold ? Typeface.create("sans-serif", Typeface.BOLD) : Typeface.create("sans-serif", Typeface.NORMAL));
            c.drawText(value, x, y, paint);
        }
        private void centered(Canvas c, String value, float centerX, float y, float size, int color, boolean bold) {
            paint.setTextSize(size);
            paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
            text(c, value, centerX - paint.measureText(value) / 2, y, size, color, bold);
        }
        private void fitted(Canvas c, String value, float x, float y, float width, float size, int color, boolean bold) {
            paint.setTextSize(size); paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
            if (paint.measureText(value) > width) {
                int count = paint.breakText(value, true, width - paint.measureText("…"), null);
                value = value.substring(0, Math.max(0, count)) + "…";
            }
            text(c, value, x, y, size, color, bold);
        }
        private void wrapped(Canvas c, String value, float x, float y, float width, float size, float lineHeight, int maxLines, int color, boolean bold) {
            paint.setTextSize(size); paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
            String remaining = value;
            for (int line = 0; line < maxLines && !remaining.isEmpty(); line++) {
                int end = paint.breakText(remaining, true, width, null);
                if (end < remaining.length() && line < maxLines - 1) {
                    int space = remaining.lastIndexOf(' ', end);
                    if (space > 0) end = space;
                }
                if (end <= 0) break;
                if (line == maxLines - 1) { fitted(c, remaining, x, y + line * lineHeight, width, size, color, bold); break; }
                text(c, remaining.substring(0, end), x, y + line * lineHeight, size, color, bold);
                remaining = remaining.substring(end).trim();
            }
        }
        private void drawImage(Canvas c, Bitmap bitmap, RectF area) {
            float factor = Math.min(area.width() / bitmap.getWidth(), area.height() / bitmap.getHeight());
            float w = bitmap.getWidth() * factor, h = bitmap.getHeight() * factor;
            RectF target = new RectF(area.centerX() - w / 2, area.centerY() - h / 2, area.centerX() + w / 2, area.centerY() + h / 2);
            paint.setColor(Color.WHITE); c.drawBitmap(bitmap, null, target, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) return true;
            if (event.getAction() != MotionEvent.ACTION_UP) return true;
            performClick();
            wakeUntil = SystemClock.elapsedRealtime() + 30000;
            if (dimmed) { ui.removeCallbacks(clockTick); ui.post(clockTick); return true; }
            float x = (event.getX() - ox) / scale, y = (event.getY() - oy) / scale;
            // The SAM logo is a direct control target, independent of the hidden menu.
            if (page == 0 && online && sam.active) {
                boolean detailBadge = !immersiveArtwork && detailsLayout();
                // Back, pause/resume and skip act on the first tap; disabled ones just swallow it.
                int button = samButtonAt(x, y, detailBadge);
                if (button >= 0) {
                    String action = samButtonActions()[button];
                    if (action.equals("ignore")) { if (!sam.video()) confirmIgnore(); }
                    else if (action.equals("favorite")) { if (!sam.video()) sendSamCommand("favorite"); }
                    else if (!((action.equals("volume_down") && sam.volume == 0) || (action.equals("volume_up") && sam.volume == 7))) sendSamCommand(action);
                    invalidate(); return true;
                }
                RectF logo = samLogoRect(detailBadge);
                float timerX = samRowTimerX();
                boolean hit = detailBadge ? y >= logo.top - 12 && y <= 480 && ((x >= logo.left - 8 && x <= logo.right + 8)
                        || (x >= timerX - 8 && x <= timerX + samTimerWidth(SystemClock.elapsedRealtime()) + 8))
                        : x >= logo.left - 8 && x <= logo.right + 8 && y >= logo.top - 8 && y <= logo.bottom + 80;
                if (hit) { openSamControls(); return true; }
            }
            // The visible button is small, with a larger invisible touch target.
            if ((page != 0 || SystemClock.elapsedRealtime() < menuUntil)
                    && x >= 884 && x <= 960 && y >= 0 && y <= 76) {
                menuUntil = 0; navigation(); invalidate(); return true;
            }
            if (immersiveArtwork) { immersiveArtwork = false; invalidate(); return true; }
            // First tap only reveals navigation, without opening artwork or a metadata dialog.
            if (page == 0 && SystemClock.elapsedRealtime() >= menuUntil) {
                menuUntil = SystemClock.elapsedRealtime() + 8000; invalidate(); return true;
            }
            menuUntil = SystemClock.elapsedRealtime() + 8000;
            boolean details = detailsLayout();
            if (page == 0 && details && x >= textLeft && x <= 936 && y >= 65 && y <= 412 && gameMetadata != null) {
                String description = gameMetadata.description.isEmpty() ? "No English description in this pack." : gameMetadata.description;
                new AlertDialog.Builder(MonitorActivity.this).setTitle(game)
                        .setMessage(gameMetadata.year + " · " + gameMetadata.genre + "\n" + gameMetadata.developer + "\n\n" + description)
                        .setPositiveButton("Close", null).show();
                return true;
            }
            if (page == 0 && (details ? x >= 12 && x <= textLeft - 37 && y >= 34 && y <= 446 : x >= 180 && x <= 780 && y >= 12 && y <= 390)) {
                if (artwork != null) immersiveArtwork = true;
                else { artworkText = "Looking for artwork…"; requestArtwork(generation, true); }
            }
            invalidate(); return true;
        }
        @Override public boolean performClick() { super.performClick(); return true; }
    }
}
