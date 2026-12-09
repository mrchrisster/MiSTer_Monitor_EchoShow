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

    public static String cleanTitle(String title) {
        String cleaned = title.replaceAll("\\s*\\([^)]*\\)|\\s*\\[[^]]*\\]", "").trim();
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
            default: return "";
        }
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
        return value.matches("(?i)(disc|disk|rev|v\\d|beta|proto|demo|sample|set [0-9]|bootleg|hack).*") || value.matches("\\d{4}.*") ? "" : value;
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
            default: return key;
        }
    }
}
