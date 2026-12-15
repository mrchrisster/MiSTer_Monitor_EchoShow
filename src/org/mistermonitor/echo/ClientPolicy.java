package org.mistermonitor.echo;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Platform-independent rules shared by networking and cache management. */
public final class ClientPolicy {
    private ClientPolicy() {}

    public static String normalizeAddress(String input) {
        String value = input.trim();
        if (!value.contains("://")) value = "http://" + value;
        URI uri = URI.create(value);
        if (!"http".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath()))) {
            throw new IllegalArgumentException("Enter a hostname or IP, optionally with :port. Use HTTP.");
        }
        int port = uri.getPort() == -1 ? 8081 : uri.getPort();
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid port.");
        String host = uri.getHost();
        if (host.contains(":") && !host.startsWith("[")) host = "[" + host + "]";
        return "http://" + host.toLowerCase(java.util.Locale.ROOT) + ":" + port;
    }

    public static String discoveryAddress(String reply, String sourceIp) {
        if (!reply.matches("MMON_SERVER_V1:[0-9]{1,5}")) return null;
        if (!sourceIp.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return null;
        for (String octet : sourceIp.split("\\.")) if (Integer.parseInt(octet) > 255) return null;
        try { return normalizeAddress(sourceIp + ":" + reply.substring("MMON_SERVER_V1:".length())); }
        catch (IllegalArgumentException invalid) { return null; }
    }

    public static String identity(String server, String core, String game, String path) {
        return server + "\n" + core + "\n" + game + "\n" + path;
    }

    public static String cacheName(String identity) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte b : bytes) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            return result.toString() + ".img";
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static boolean acceptsArtwork(String expectedIdentity, long expectedSeq,
                                          String currentIdentity, long currentSeq) {
        return expectedIdentity.equals(currentIdentity) && expectedSeq == currentSeq;
    }

    public static long retryDelay(int attempt) {
        return attempt <= 1 ? 60000 : attempt == 2 ? 120000 : 300000;
    }

    /**
     * Drops the rank from a game in a best-of list ("…/Top 100 List - GameFAQs.com/057 Shadow Man (USA)"
     * -> "Shadow Man (USA)"). Only inside a folder named as a list, so titles such as
     * "007 - NightFire" or "1942" elsewhere are untouched.
     */
    public static String withoutListNumber(String title, String path) {
        String folder = path == null ? "" : path.replace('\\', '/');
        folder = folder.contains("/") ? folder.substring(0, folder.lastIndexOf('/')) : "";
        if (!folder.toLowerCase(java.util.Locale.ROOT).matches(".*\\b(top ?\\d+|best|list|ranking|greatest)\\b[^/]*$")) return title;
        String stripped = title.replaceFirst("^\\d{1,3}\\s*[-.)]?\\s+", "");
        return stripped.isEmpty() ? title : stripped;
    }

    /** Drops a " - Translated ..." note that sits outside brackets, keeping any tags after it. */
    static String dropTranslationNote(String name) {
        return name.replaceFirst("(?i)\\s+-\\s+(?:english\\s+)?(?:re)?translat(?:ed|ion)\\b[^()\\[\\]]*", " ").trim().replaceAll("\\s{2,}", " ");
    }

    public static String cleanTitle(String title) {
        String cleaned = dropTranslationNote(title).replaceAll("\\s*\\([^)]*\\)|\\s*\\[[^]]*\\]", "").trim();
        // Catalogues sort articles after the name; only change the displayed title.
        java.util.regex.Matcher article = java.util.regex.Pattern.compile(
                "(?i)^(.+?),\\s*(The|An|A)(?=\\s*(?:$|:|[-–—]))").matcher(cleaned);
        if (article.find()) {
            String word = article.group(2).toLowerCase(java.util.Locale.ROOT);
            word = Character.toUpperCase(word.charAt(0)) + word.substring(1);
            cleaned = word + " " + article.group(1).trim() + cleaned.substring(article.end());
        }
        return cleaned;
    }

    /**
     * The pack folder for a loaded file. Some cores play both cartridges and CDs: the Neo Geo core runs
     * Neo Geo CD discs and the TurboGrafx-16 core runs PC Engine CD discs. A disc image there belongs
     * to the CD catalogue, not the cartridge one.
     */
    /**
     * The system a snapshot's game belongs to. The server leaves game_system empty for arcade cores it
     * does not know (the Laserdisc cores: core_raw is then the setname, "maddog"), so an arcade game,
     * flagged by is_arcade or an .mra path, is "Arcade"; otherwise core_raw stands in.
     */
    public static String gameSystem(String gameSystem, String coreRaw, boolean isArcade, String path) {
        if (gameSystem != null && !gameSystem.trim().isEmpty()) return gameSystem;
        if (isArcade || (path != null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".mra"))) return "Arcade";
        return coreRaw == null ? "" : coreRaw;
    }

    /**
     * A Wikipedia summary's lead image as a cover fallback: for a game article it is nearly always the box
     * art or the arcade flyer. Only raster images on upload.wikimedia.org; SVGs (logos) are not covers.
     */
    public static String wikiImageUrl(String source) {
        if (source == null) return "";
        String url = source.trim();
        if (!url.startsWith("https://upload.wikimedia.org/")) return "";
        String path = url.replaceFirst("[?#].*$", "");
        if (!path.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(jpe?g|png|webp)$")) return "";
        return path;
    }

    public static String discSystem(String packSystem, String path) {
        boolean disc = path.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(chd|cue|iso|ccd)$");
        if (!disc) return packSystem;
        if (packSystem.equals("NEOGEO")) return "NeoGeo-CD";
        if (packSystem.equals("TGFX16")) return "TGFX16-CD";
        return packSystem;
    }

    /** libretro-thumbnails repository for a published-pack system folder; empty when unmapped. */
    public static String libretroRepo(String packSystem) {
        switch (packSystem) {
            case "CD-i": return "Philips_-_CD-i";
            case "NES": return "Nintendo_-_Nintendo_Entertainment_System";
            case "SNES": return "Nintendo_-_Super_Nintendo_Entertainment_System";
            case "N64": return "Nintendo_-_Nintendo_64";
            case "GAMEBOY": return "Nintendo_-_Game_Boy";
            case "GBC": return "Nintendo_-_Game_Boy_Color";
            case "GBA": return "Nintendo_-_Game_Boy_Advance";
            case "Genesis": return "Sega_-_Mega_Drive_-_Genesis";
            case "SMS": return "Sega_-_Master_System_-_Mark_III";
            case "GameGear": return "Sega_-_Game_Gear";
            case "MegaCD": return "Sega_-_Mega-CD_-_Sega_CD";
            case "S32X": return "Sega_-_32X";
            case "Saturn": return "Sega_-_Saturn";
            case "PSX": return "Sony_-_PlayStation";
            case "TGFX16": return "NEC_-_PC_Engine_-_TurboGrafx_16";
            case "TGFX16-CD": return "NEC_-_PC_Engine_CD_-_TurboGrafx-CD";
            case "Atari2600": return "Atari_-_2600";
            case "ATARI7800": return "Atari_-_7800";
            case "AtariLynx": return "Atari_-_Lynx";
            case "NEOGEO": return "SNK_-_Neo_Geo";
            case "NeoGeo-CD": return "SNK_-_Neo_Geo_CD";
            case "NeoGeoPocket": return "SNK_-_Neo_Geo_Pocket";
            case "NeoGeoPocket-Color": return "SNK_-_Neo_Geo_Pocket_Color";
            case "3DO": return "The_3DO_Company_-_3DO";
            case "Jaguar": return "Atari_-_Jaguar";
            case "ATARI5200": return "Atari_-_5200";
            case "Intellivision": return "Mattel_-_Intellivision";
            case "Coleco": return "Coleco_-_ColecoVision";
            case "VECTREX": return "GCE_-_Vectrex";
            case "SG-1000": return "Sega_-_SG-1000";
            case "FDS": return "Nintendo_-_Family_Computer_Disk_System";
            case "VirtualBoy": return "Nintendo_-_Virtual_Boy";
            case "Satellaview": return "Nintendo_-_Satellaview";
            case "WonderSwan": return "Bandai_-_WonderSwan";
            case "WonderSwanColor": return "Bandai_-_WonderSwan_Color";
            case "AmigaCD32": return "Commodore_-_CD32";
            case "ODYSSEY2": return "Magnavox_-_Odyssey2";
            case "SuperGrafx": return "NEC_-_PC_Engine_SuperGrafx";
            default: break;
        }
        // Systems outside the published packs, keyed by MiSTer core / system name.
        switch (systemLogo(packSystem)) {
            case "c64": return "Commodore_-_64";
            case "amiga": case "minimig": return "Commodore_-_Amiga";
            case "vic20": return "Commodore_-_VIC-20";
            case "msx": case "msx1": return "Microsoft_-_MSX";
            case "msx2": return "Microsoft_-_MSX2";
            case "zxspectrum": return "Sinclair_-_ZX_Spectrum";
            case "amstradcpc": case "amstrad": return "Amstrad_-_CPC";
            case "atarist": return "Atari_-_ST";
            case "x68000": return "Sharp_-_X68000";
            case "cdi": case "philipscdi": return "Philips_-_CD-i";
            case "dos": return "DOS";
            default: return "";
        }
    }

    /**
     * True when a libretro repository names its images after free-form titles instead of the ROM
     * file (DOS: "Disney's Aladdin", "Ultima IV_ Quest of the Avatar"), so a file name only finds
     * its cover through the repository's title list and {@link #bestLibretroTitle}.
     */
    public static boolean libretroNeedsTitleIndex(String repo) {
        // MiSTer launches DOS and X68000 games from MGL files named after the bare title, while
        // libretro names them free-form (DOS) or TOSEC-style ("Title (1990)(Maker)(Disk 1 of 2)").
        return "DOS".equals(repo) || "Sharp_-_X68000".equals(repo);
    }

    /** SHA of a folder ("Named_Boxarts") in a GitHub git/trees listing; empty when absent. */
    public static String gitTreeSha(String treeJson, String folder) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\{[^{}]*\"path\"\\s*:\\s*\"" + java.util.regex.Pattern.quote(folder) + "\"[^{}]*\\}").matcher(treeJson);
        if (!m.find()) return "";
        java.util.regex.Matcher sha = java.util.regex.Pattern.compile("\"sha\"\\s*:\\s*\"([0-9a-f]{40})\"").matcher(m.group());
        return sha.find() ? sha.group(1) : "";
    }

    /** Image titles (".png" removed) in a GitHub git/trees listing of one thumbnail folder. */
    public static java.util.List<String> gitTreeImages(String treeJson) {
        java.util.List<String> out = new java.util.ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"path\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\\.png\"").matcher(treeJson);
        while (m.find()) out.add(decodeJsonString(m.group(1)));
        return out;
    }

    private static String decodeJsonString(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) { out.append(c); continue; }
            char e = s.charAt(++i);
            if (e == 'u' && i + 4 < s.length()) { out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
            else if (e == 'n') out.append('\n');
            else if (e == 't') out.append('\t');
            else out.append(e);
        }
        return out.toString();
    }

    /**
     * The libretro title that best names a game called {@code query} (an MGL or disk-image name such
     * as "Aladdin", "Ultima IV", "The Dig", "Warcraft - Orcs and Humans"); null when none is close.
     * Tried in order: the same title; a title whose main part (before " - ", "_ " or ": ") is the
     * query; a possessive title ending in the query ("Disney's Aladdin", "Sid Meier's Civilization");
     * then the query's own main part against both. Ties prefer an untagged, shorter title.
     */
    public static String bestLibretroTitle(java.util.Collection<String> titles, String query) {
        if (query == null || titles == null) return null;
        java.util.Map<String, String> exact = new java.util.HashMap<>(), main = new java.util.HashMap<>(), owner = new java.util.HashMap<>();
        java.util.regex.Pattern possessive = java.util.regex.Pattern.compile("['\u2019]s ");
        for (String t : titles) {
            keep(exact, titleKey(t), t);
            keep(main, titleKey(mainTitle(t)), t);
            java.util.regex.Matcher m = possessive.matcher(t);
            if (m.find()) keep(owner, titleKey(t.substring(m.end())), t);
        }
        String q = titleKey(query), qMain = titleKey(mainTitle(query));
        String[][] order = {{q, "e"}, {q, "m"}, {q, "o"}, {qMain, "e"}, {qMain, "m"}};
        for (String[] step : order) {
            if (step[0].isEmpty()) continue;
            java.util.Map<String, String> table = step[1].equals("e") ? exact : step[1].equals("m") ? main : owner;
            String hit = table.get(step[0]);
            if (hit != null) return hit;
        }
        String spelled = byAbbreviation(exact, query);
        if (spelled != null) return spelled;
        // Last resort: the one game whose full title ends with the name ("Monkey Island" ->
        // "Secret of Monkey Island, The"). Two or more such games ("Curse of …") is a guess: none.
        if (q.indexOf(' ') > 0) {
            String found = null;
            for (java.util.Map.Entry<String, String> e : exact.entrySet()) {
                if (!e.getKey().endsWith(" " + q)) continue;
                if (e.getValue().contains(" + ") || e.getValue().toLowerCase(java.util.Locale.ROOT).contains("compilation")) continue;
                if (found != null) return null;
                found = e.getValue();
            }
            return found;
        }
        return null;
    }

    /**
     * A translation table (res/raw/amiga_titles.tsv): "SAM name TAB display title TAB libretro box-art name"
     * per line, '#' lines ignored. Keyed by the exact SAM name and by its lower-case form.
     */
    public static java.util.Map<String, String[]> titleTable(String tsv) {
        java.util.Map<String, String[]> table = new java.util.HashMap<>();
        for (String line : tsv.split("\r?\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] cols = line.split("\t");
            if (cols.length < 3 || cols[0].isEmpty()) continue;
            String[] entry = {cols[1].trim(), cols[2].trim()};
            table.put(cols[0], entry);
            table.putIfAbsent(cols[0].toLowerCase(java.util.Locale.ROOT), entry);
        }
        return table;
    }

    /**
     * A per-system game table (res/raw/x68000_games.tsv, from LaunchBox), keyed by the MiSTer MGL name:
     * {title, year, genre, developer, box image, box kind, title-screen image, description}.
     */
    public static java.util.Map<String, String[]> gameTable(String tsv) {
        java.util.Map<String, String[]> table = new java.util.HashMap<>();
        for (String line : tsv.split("\r?\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] cols = line.split("\t", -1);
            if (cols.length < 9 || cols[0].isEmpty()) continue;
            String[] entry = java.util.Arrays.copyOfRange(cols, 1, 9);
            table.put(cols[0], entry);
            table.putIfAbsent(cols[0].toLowerCase(java.util.Locale.ROOT), entry);
        }
        return table;
    }

    /** Whether a system's games are described by the bundled LaunchBox table. */
    public static boolean hasGameTable(String system) {
        return "x68000".equals(systemLogo(system == null ? "" : system));
    }

    /** A LaunchBox Games Database image by file name; null for none. */
    public static String launchBoxImageUrl(String file) {
        if (file == null || file.isEmpty() || !file.matches("[A-Za-z0-9._-]+")) return null;
        return "https://images.launchbox-app.com/" + file;
    }

    /** {display title, libretro name} for a game name, or null when the table does not list it. */
    public static String[] titleEntry(java.util.Map<String, String[]> table, String name) {
        if (table == null || name == null) return null;
        String[] entry = table.get(name.trim());
        return entry != null ? entry : table.get(name.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** Wikipedia full-text search for a game's article; the first few hits are checked with {@link #wikiAccepts}. */
    public static String wikiSearchUrl(String title) {
        try {
            return "https://en.wikipedia.org/w/api.php?action=query&list=search&srlimit=3&format=json&srsearch="
                    + java.net.URLEncoder.encode(title + " video game", "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }

    /** Wikipedia REST summary (lead paragraph and short description) of an article. */
    public static String wikiSummaryUrl(String page) {
        try {
            return "https://en.wikipedia.org/api/rest_v1/page/summary/"
                    + java.net.URLEncoder.encode(page.replace(' ', '_'), "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }

    /**
     * True when a Wikipedia article is about the game: its short description names a video game, and
     * its title is the game's title (whole or before the subtitle, numerals and articles ignored).
     * Every number in the game's title must be in the article's, so "Kyrandia - Book 2" does not take
     * the Book One article.
     */
    public static boolean wikiAccepts(String game, String page, String shortDescription) {
        String kind = shortDescription == null ? "" : shortDescription.toLowerCase(java.util.Locale.ROOT);
        // "Video game series" / "franchise" articles cover many games: their developer and text are wrong for one.
        if (!kind.contains("video game") || kind.contains("series") || kind.contains("franchise")) return false;
        String g = titleKey(game), p = titleKey(page.replaceAll("\\s*\\([^)]*\\)$", ""));
        if (g.isEmpty() || p.isEmpty()) return false;
        // A possessive credit before the title: "Sid Meier's Colonization", "Disney's Aladdin".
        java.util.regex.Matcher owner = java.util.regex.Pattern.compile("^[^:]{2,40}?['’]s (.+)$").matcher(page);
        if (owner.find() && wikiAccepts(game, owner.group(1), shortDescription))
            return true;
        if (!(g.equals(p) || titleKey(mainTitle(game)).equals(titleKey(mainTitle(page))) || g.equals(titleKey(mainTitle(page)))))
            return false;
        java.util.Set<String> pageWords = new java.util.HashSet<>(java.util.Arrays.asList(p.split(" ")));
        for (String word : g.split(" ")) if (word.matches("\\d+") && !pageWords.contains(word)) return false;
        return true;
    }

    /** Release year from a Wikipedia short description ("1992 video game"); empty when none. */
    public static String wikiYear(String shortDescription) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b(19[5-9]\\d|20\\d\\d)\\b").matcher(shortDescription == null ? "" : shortDescription);
        return m.find() ? m.group(1) : "";
    }

    private static final String[] GENRES = {"point-and-click adventure", "text adventure", "interactive fiction",
            "role-playing", "action role-playing", "real-time strategy", "turn-based strategy", "strategy",
            "first-person shooter", "shoot 'em up", "shooter", "beat 'em up", "fighting", "platform", "puzzle",
            "racing", "flight simulator", "combat flight simulator", "space trading", "construction and management simulation",
            "city-building", "simulation", "sports", "pinball", "adventure", "action-adventure", "action"};

    /** Genre named in the first sentence of a Wikipedia lead ("is a role-playing video game"); empty when none. */
    public static String wikiGenre(String extract) {
        String first = firstSentence(extract).toLowerCase(java.util.Locale.ROOT);
        String best = "";
        for (String genre : GENRES)
            if (genre.length() > best.length() && java.util.regex.Pattern.compile("(^|[^a-z-])" + java.util.regex.Pattern.quote(genre) + "([^a-z-]|$)").matcher(first).find())
                best = genre;
        return best.isEmpty() ? "" : Character.toUpperCase(best.charAt(0)) + best.substring(1);
    }

    /** Developer named in a Wikipedia lead ("developed by Westwood Studios and published by …"); empty when none. */
    public static String wikiDeveloper(String extract) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\bdeveloped (?:jointly )?by ([A-Z0-9][^,.;()]*?)(?= and | for |, |\\. |\\.$|;| in \\d| in [A-Z]|$)")
                .matcher(extract == null ? "" : extract);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String firstSentence(String text) {
        if (text == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\.\\s+[A-Z]").matcher(text);
        return m.find() ? text.substring(0, m.start() + 1) : text;
    }

    /**
     * The one title that spells out a capitalised abbreviation in the name: "Graham Gooch WCC" ->
     * "Graham Gooch World Class Cricket". Other words must match in order and the whole title must be
     * used; null when the name has no abbreviation or more than one title fits.
     */
    private static String byAbbreviation(java.util.Map<String, String> exact, String query) {
        String raw = query.replaceAll("\\s*[(\\[][^)\\]]*[)\\]]", "").trim();
        String[] words = raw.split("[^A-Za-z0-9']+");
        java.util.List<String> pattern = new java.util.ArrayList<>(); // lower-case word, or "#ABC" for an abbreviation
        boolean any = false;
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (w.matches("[A-Z]{2,5}") && romanNumber(w.toLowerCase(java.util.Locale.ROOT)) == 0) { pattern.add("#" + w.toLowerCase(java.util.Locale.ROOT)); any = true; }
            else pattern.add(titleKey(w));
        }
        if (!any || pattern.size() < 2) return null;
        String found = null;
        for (java.util.Map.Entry<String, String> e : exact.entrySet()) {
            if (!spells(pattern, 0, e.getKey().split(" "), 0)) continue;
            if (found != null) return null;
            found = e.getValue();
        }
        return found;
    }

    private static boolean spells(java.util.List<String> pattern, int p, String[] title, int t) {
        if (p == pattern.size()) return t == title.length;
        String part = pattern.get(p);
        if (part.isEmpty()) return spells(pattern, p + 1, title, t);
        if (!part.startsWith("#")) return t < title.length && title[t].equals(part) && spells(pattern, p + 1, title, t + 1);
        String letters = part.substring(1);
        if (t + letters.length() > title.length) return false;
        for (int i = 0; i < letters.length(); i++) if (title[t + i].isEmpty() || title[t + i].charAt(0) != letters.charAt(i)) return false;
        return spells(pattern, p + 1, title, t + letters.length());
    }

    private static void keep(java.util.Map<String, String> table, String key, String title) {
        if (key.isEmpty()) return;
        String old = table.get(key);
        if (old == null || rank(title) < rank(old) || (rank(title) == rank(old) && title.compareTo(old) < 0)) table.put(key, title);
    }

    private static int rank(String title) {
        return (title.contains("(") ? 1000 : 0) + title.length();
    }

    private static String mainTitle(String title) {
        return title.split("\\s+-\\s+|_\\s|:\\s", 2)[0];
    }

    /** Lower-case words only: tags, punctuation, apostrophes and a leading or trailing article dropped. */
    static String titleKey(String title) {
        String s = title.toLowerCase(java.util.Locale.ROOT);
        s = s.replaceAll("\\s*[(\\[][^)\\]]*[)\\]]", "");
        s = s.replace(" _ ", " & "); // libretro writes "Tom & Jerry" as "Tom _ Jerry"
        s = s.replace("&", " and ");
        s = s.replaceAll(", (the|a|an)$", "");
        s = s.replaceAll("['\u2019]", "");
        s = s.replaceAll("[^a-z0-9]+", " ").trim();
        s = s.replaceAll("^(the|a|an) ", "");
        // Sequels are numbered either way ("Might and Magic IV" / "Might and Magic 4"): use digits.
        // A lone "x" or "i" is left alone unless it ends the title ("Zork I"), since both are also words.
        StringBuilder out = new StringBuilder();
        String[] words = s.split(" ");
        for (int i = 0; i < words.length; i++) {
            int n = romanNumber(words[i]);
            boolean ambiguous = words[i].equals("i") || words[i].equals("x");
            if (out.length() > 0) out.append(' ');
            out.append(n > 0 && (!ambiguous || i == words.length - 1) && i > 0 ? Integer.toString(n) : words[i]);
        }
        return out.toString();
    }

    private static final String[] ROMAN = {"", "i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x",
            "xi", "xii", "xiii", "xiv", "xv", "xvi", "xvii", "xviii", "xix", "xx"};

    private static final String[] NUMBER_WORDS = {"", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"};

    /** 1–20 for a Roman numeral, 1–10 for an English number word ("Book One" / "Book 1"); 0 otherwise. */
    private static int romanNumber(String word) {
        for (int n = 1; n < ROMAN.length; n++) if (ROMAN[n].equals(word)) return n;
        for (int n = 1; n < NUMBER_WORDS.length; n++) if (NUMBER_WORDS[n].equals(word)) return n;
        return 0;
    }

    /**
     * The name, then the name with its trailing (…) / […] tags removed one at a time:
     * "Game (USA) (Rev 1) [!]" -> "Game (USA) (Rev 1)" -> "Game (USA)" -> "Game". Used as fallbacks
     * when an exact name is not in a catalogue.
     */
    public static java.util.List<String> nameVariants(String name) {
        java.util.List<String> out = tagVariants(name);
        // GoodTools-style translation or hack credits glued onto the title without brackets,
        // e.g. "Nazo no Murasamejou T+Eng Spinner 8" or "Mario Hack by X": try the title before them.
        java.util.regex.Matcher credit = java.util.regex.Pattern
                .compile("\\s+(T[+-][A-Z][A-Za-z]{1,3}\\b|Hack\\b|by\\s).*$").matcher(name.trim());
        if (credit.find() && credit.start() > 0)
            for (String v : tagVariants(name.trim().substring(0, credit.start()))) if (!out.contains(v)) out.add(v);
        // Translation note glued on with a dash, before the tags: "Battle Blues - Translated (Korea)".
        String untranslated = dropTranslationNote(name.trim());
        if (!untranslated.equals(name.trim()))
            for (String v : tagVariants(untranslated)) if (!out.contains(v)) out.add(v);
        return out;
    }

    private static java.util.List<String> tagVariants(String name) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String value = name.trim();
        java.util.regex.Pattern tail = java.util.regex.Pattern.compile("\\s*(\\([^()]*\\)|\\[[^\\]]*\\])\\s*$");
        while (!value.isEmpty() && out.size() < 8) {
            if (!out.contains(value)) out.add(value);
            java.util.regex.Matcher m = tail.matcher(value);
            if (!m.find()) break;
            value = value.substring(0, m.start()).trim();
        }
        return out;
    }

    /** libretro box-art URLs for the ROM file name and its tag-stripped variants, most specific first. */
    public static java.util.List<String> libretroCoverUrls(String packSystem, String path) {
        java.util.List<String> urls = new java.util.ArrayList<>();
        String file = path.replace('\\', '/');
        file = file.substring(file.lastIndexOf('/') + 1);
        int dot = file.lastIndexOf('.');
        if (dot > 0) file = file.substring(0, dot);
        for (String variant : nameVariants(file)) {
            String url = libretroCoverUrl(packSystem, "/" + variant + ".x");
            if (url != null && !urls.contains(url)) urls.add(url);
            if (urls.size() == 4) break;
        }
        // No box art anywhere: the game's own title screen, then a screenshot, beats a placeholder.
        java.util.List<String> boxes = new java.util.ArrayList<>(urls.subList(0, Math.min(3, urls.size())));
        for (String folder : new String[]{"/Named_Titles/", "/Named_Snaps/"})
            for (String box : boxes) urls.add(box.replace("/Named_Boxarts/", folder));
        return urls;
    }

    /** Box-art URL in libretro-thumbnails, named after the No-Intro/Redump file name; null if unusable. */
    public static String libretroCoverUrl(String packSystem, String path) {
        String repo = libretroRepo(packSystem);
        String file = path.replace('\\', '/');
        file = file.substring(file.lastIndexOf('/') + 1);
        int dot = file.lastIndexOf('.');
        if (dot > 0) file = file.substring(0, dot);
        if (repo.isEmpty() || file.trim().isEmpty()) return null;
        // libretro replaces these characters with underscores in thumbnail names.
        file = file.replaceAll("[&*/:`<>?\\\\|\"]", "_");
        try {
            return "https://raw.githubusercontent.com/libretro-thumbnails/" + repo + "/HEAD/Named_Boxarts/"
                    + java.net.URLEncoder.encode(file + ".png", "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }

    /** ScreenScraper systemeid for a pack folder or MiSTer core name; 0 when unmapped (IDs per Skyscraper). */
    public static int screenScraperSystem(String system) {
        switch (system) {
            case "NES": return 3; case "SNES": return 4; case "N64": return 14; case "FDS": return 106;
            case "GAMEBOY": return 9; case "GBC": return 10; case "GBA": return 12; case "VirtualBoy": return 11;
            case "Genesis": return 1; case "SMS": return 2; case "GameGear": return 21; case "MegaCD": return 20;
            case "S32X": return 19; case "Saturn": return 22; case "SG-1000": return 109;
            case "PSX": return 57; case "TGFX16": return 31; case "TGFX16-CD": return 114;
            case "Atari2600": return 26; case "ATARI5200": return 40; case "ATARI7800": return 41;
            case "AtariLynx": return 28; case "Jaguar": return 27;
            case "NEOGEO": return 142; case "NeoGeo-CD": return 70; case "NeoGeoPocket": return 25; case "NeoGeoPocket-Color": return 82;
            case "3DO": return 29; case "Intellivision": return 115; case "Coleco": return 48; case "VECTREX": return 102;
            case "WonderSwan": return 45; case "WonderSwanColor": return 46; case "ODYSSEY2": return 104;
            case "CD-i": return 133; case "Arcade": return 75;
            default: break;
        }
        switch (systemLogo(system)) {
            case "c64": return 66; case "amiga": case "minimig": return 64; case "vic20": return 73;
            case "msx": case "msx1": return 113; case "msx2": return 116; case "zxspectrum": return 76;
            case "amstradcpc": case "amstrad": return 65; case "atarist": return 42; case "x68000": return 79;
            case "cdi": return 133;
            default: return 0;
        }
    }

    private static String query(String... pairs) {
        StringBuilder out = new StringBuilder();
        try {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                if (pairs[i + 1] == null || pairs[i + 1].isEmpty()) continue;
                out.append(out.length() == 0 ? "?" : "&").append(pairs[i]).append('=')
                        .append(java.net.URLEncoder.encode(pairs[i + 1], "UTF-8"));
            }
        } catch (java.io.UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
        return out.toString();
    }

    /** ScreenScraper jeuInfos lookup by checksum, file name and size (exact matches only). */
    public static String screenScraperInfoUrl(String[] login, int system, String romName, long size, String crc, String md5, String sha1) {
        return "https://api.screenscraper.fr/api2/jeuInfos.php" + query("devid", login[0], "devpassword", login[1],
                "softname", "MiSTerMonitorEchoShow", "ssid", login[2], "sspassword", login[3], "output", "json",
                "systemeid", String.valueOf(system), "romtype", "rom", "romnom", romName,
                "romtaille", size > 0 ? String.valueOf(size) : "", "crc", crc, "md5", md5, "sha1", sha1);
    }

    /** ScreenScraper text search; callers must confirm the title before trusting a result. */
    public static String screenScraperSearchUrl(String[] login, int system, String title) {
        return "https://api.screenscraper.fr/api2/jeuRecherche.php" + query("devid", login[0], "devpassword", login[1],
                "softname", "MiSTerMonitorEchoShow", "ssid", login[2], "sspassword", login[3], "output", "json",
                "systemeid", String.valueOf(system), "recherche", title);
    }

    /** True when two titles are the same game name, ignoring tags, case and punctuation. */
    public static boolean sameTitle(String a, String b) {
        String x = cleanTitle(a).toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        String y = cleanTitle(b).toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        return !x.isEmpty() && x.equals(y);
    }

    /** ScreenScraper region codes to prefer, starting with the ROM's own region tag. */
    public static java.util.List<String> screenScraperRegions(String romName) {
        java.util.List<String> order = new java.util.ArrayList<>();
        String tags = romName.toLowerCase(java.util.Locale.ROOT);
        String[][] known = {{"usa", "us"}, {"europe", "eu"}, {"japan", "jp"}, {"world", "wor"}, {"korea", "kr"},
                {"france", "fr"}, {"germany", "de"}, {"spain", "sp"}, {"italy", "it"}, {"brazil", "br"},
                {"australia", "au"}, {"uk", "uk"}, {"netherlands", "nl"}, {"belgium", "eu"}};
        java.util.regex.Matcher group = java.util.regex.Pattern.compile("\\(([^)]*)\\)").matcher(tags);
        while (group.find())
            for (String part : group.group(1).split(",\\s*"))
                for (String[] k : known) if (part.trim().equals(k[0]) && !order.contains(k[1])) order.add(k[1]);
        for (String fallback : new String[]{"wor", "us", "eu", "ss", "jp"}) if (!order.contains(fallback)) order.add(fallback);
        return order;
    }

    /** Picks a cover from ScreenScraper media rows {type, region, url}: wanted style, then the other, by region. */
    public static String pickScreenScraperMedia(java.util.List<String[]> media, String style, java.util.List<String> regions) {
        String first = style.equals("box3d") ? "box-3D" : "box-2D", second = style.equals("box3d") ? "box-2D" : "box-3D";
        for (String type : new String[]{first, second, "mixrbv2"}) {
            for (String region : regions)
                for (String[] row : media) if (type.equals(row[0]) && region.equals(row[1]) && !row[2].isEmpty()) return row[2];
            for (String[] row : media) if (type.equals(row[0]) && !row[2].isEmpty()) return row[2];
        }
        return null;
    }

    /** Decodes the few HTML entities that appear in pack text (e.g. &quot;). */
    public static String decodeEntities(String value) {
        if (value.indexOf('&') < 0) return value;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("&(#[0-9]+|#x[0-9a-fA-F]+|quot|amp|apos|lt|gt|nbsp);").matcher(value);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String e = m.group(1), r;
            switch (e) {
                case "quot": r = "\""; break; case "amp": r = "&"; break; case "apos": r = "'"; break;
                case "lt": r = "<"; break; case "gt": r = ">"; break; case "nbsp": r = " "; break;
                default:
                    int code = e.startsWith("#x") ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
                    r = new String(Character.toChars(code));
            }
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(r));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** First parenthesised tag of a ROM name, used as a small region label (e.g. "Korea"). */
    public static String regionTag(String name) {
        java.util.regex.Matcher tag = java.util.regex.Pattern.compile("\\(([^)]{2,24})\\)").matcher(name);
        if (!tag.find()) return "";
        String value = tag.group(1).trim();
        // Amiga chipset tags ("(OCS)", "(AGA)") name hardware, not a region.
        return value.matches("(?i)(disc|disk|rev|v\\d|beta|proto|demo|sample|set [0-9]|bootleg|hack).*") || value.matches("\\d{4}.*")
                || value.matches("(?i)ocs|ecs|aga|cd32|cdtv|ocs/ecs|ecs/aga") ? "" : value;
    }

    /** Splits a system name for the no-cover plate: maker on a small line, model large. */
    public static String[] plateLines(String system) {
        String value = system.trim();
        int space = value.indexOf(' ');
        if (space <= 0) return new String[]{"", value};
        String maker = value.substring(0, space);
        return maker.matches("(?i)philips|sega|nintendo|sony|nec|snk|atari|commodore|sinclair|bandai|coleco|mattel|magnavox|amstrad|acorn|sharp|panasonic|apple")
                ? new String[]{maker.toUpperCase(java.util.Locale.ROOT), value.substring(space + 1).trim()}
                : new String[]{"", value};
    }

    public static String systemLogo(String system) {
        String key = system.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
        switch (key) {
            case "neogeocd": return "neogeocd";
            case "snkneogeo": return "neogeo";
            case "supernintendo": case "supernintendoentertainmentsystem": return "snes";
            case "nintendoentertainmentsystem": case "famicom": case "fds": return "nes";
            case "genesis": case "segagenesis": case "segamegadrive": return "megadrive";
            case "sms": case "segamastersystem": return "mastersystem";
            case "gameboy": return "gb";
            case "gameboycolor": return "gbc";
            case "gameboyadvance": return "gba";
            case "playstation": case "sonyplaystation": return "psx";
            case "sharpx68000": case "x68k": return "x68000";
            case "turbografx16": case "turbografx": case "pce": case "tgfx16": case "turbografx16pcengine":
            case "tgfx16cd": case "pcenginecd": case "turbografxcd": case "turbografx16cdpcenginecd": return "pcengine";
            case "nintendonesfamicom": return "nes";
            case "supernintendosuperfamicom": return "snes";
            case "segagenesismegadrive": case "md": return "megadrive";
            case "nintendogameboy": return "gb";
            case "nintendogameboycolor": return "gbc";
            case "nintendogameboyadvance": return "gba";
            case "segasaturn": return "saturn";
            case "s32x": return "sega32x";
            case "segamegacdsegacd": case "megacdsegacd": return "segacd";
            case "minimig": case "commodoreamiga": return "amiga";
            case "amstrad": return "amstradcpc";
            case "coleco": return "colecovision";
            case "gg": case "segagamegear": return "gamegear";
            case "commodore64": return "c64";
            case "spectrum": return "zxspectrum";
            case "lynx": return "atarilynx";
            case "nintendo64": return "n64";
            case "megacd": return "segacd";
            case "32x": return "sega32x";
            case "philipscdi": case "cdimono1": return "cdi";
            case "panasonic3do": case "3dointeractivemultiplayer": return "3do";
            case "atarijaguar": return "jaguar";
            case "atari5200supersystem": return "atari5200";
            case "mattelintellivision": return "intellivision";
            case "gcevectrex": return "vectrex";
            case "sg1000": case "segasg1000": return "sg1000";
            case "nintendovirtualboy": case "vb": return "virtualboy";
            case "bandaiwonderswan": case "ws": return "wonderswan";
            case "bandaiwonderswancolor": case "wsc": return "wonderswancolor";
            case "neogeopocket": case "snkneogeopocket": return "ngp";
            case "neogeopocketcolor": case "snkneogeopocketcolor": case "ngpc": return "ngpc";
            case "cd32": case "commodoreamigacd32": return "amigacd32";
            case "odyssey2": case "magnavoxodyssey2": case "videopac": case "philipsvideopac": return "odyssey2";
            case "pcenginesupergrafx": case "sgx": return "supergrafx";
            case "vic20": case "commodorevic20": return "vic20";
            case "msx1": case "msx2": case "msx2plus": return "msx";
            case "satellaview": return "snes";
            case "sgb": case "supergameboy": return "gb";
            case "ao486": case "pcdos": case "msdos": case "pc486dx100": return "dos";
            default: return key;
        }
    }
}
