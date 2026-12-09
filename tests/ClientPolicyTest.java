import org.mistermonitor.echo.ClientPolicy;

public final class ClientPolicyTest {
    private static int count;
    private static void check(boolean value, String message) {
        count++;
        if (!value) throw new AssertionError(message);
    }
    private static void rejects(String value) {
        boolean rejected = false;
        try { ClientPolicy.normalizeAddress(value); } catch (IllegalArgumentException e) { rejected = true; }
        check(rejected, "Should reject " + value);
    }
    public static void main(String[] args) {
        check(ClientPolicy.normalizeAddress("192.168.100.133").equals("http://192.168.100.133:8081"), "Default server port");
        check(ClientPolicy.normalizeAddress(" http://mister.local:8082/ ").equals("http://mister.local:8082"), "Custom port");
        check(ClientPolicy.normalizeAddress("[::1]:8081").equals("http://[::1]:8081"), "IPv6");
        rejects(""); rejects("https://mister.local"); rejects("http://user:secret@mister.local");
        rejects("mister.local/path"); rejects("mister.local?token=secret"); rejects("mister.local:65536");
        String a = ClientPolicy.identity("http://one:8081", "3DO", "Alone in the Dark", "/usb/a.chd");
        String b = ClientPolicy.identity("http://one:8081", "3DO", "Another game", "/usb/b.chd");
        check(ClientPolicy.acceptsArtwork(a, 2, a, 2), "Current response accepted");
        check(!ClientPolicy.acceptsArtwork(a, 2, b, 3), "Old game discarded");
        check(!ClientPolicy.acceptsArtwork(a, 2, a, 0), "Server restart invalidates pending response");
        check(!ClientPolicy.acceptsArtwork(a, 2, a, 4), "Switch away and back invalidates response");
        check(!ClientPolicy.cacheName(a).equals(ClientPolicy.cacheName(b)), "Games have distinct caches");
        check(!ClientPolicy.cacheName(a).equals(ClientPolicy.cacheName(a.replace("one:8081", "two:8081"))), "Servers have distinct caches");
        check(ClientPolicy.cacheName("../unsafe").matches("[0-9a-f]{64}\\.img"), "Cache filenames cannot traverse directories");
        check(ClientPolicy.cleanTitle("Alone in the Dark (1994) (US) [!]").equals("Alone in the Dark"), "ROM tags removed");
        check(ClientPolicy.cleanTitle("King of Fighters, The").equals("The King of Fighters"), "Trailing The moved to front");
        check(ClientPolicy.cleanTitle("Legend of Zelda, The (USA) [!]").equals("The Legend of Zelda"), "Article moved after ROM tags removed");
        check(ClientPolicy.cleanTitle("Boy and His Blob, A").equals("A Boy and His Blob"), "Trailing A moved to front");
        check(ClientPolicy.cleanTitle("American Tail, An").equals("An American Tail"), "Trailing An moved to front");
        check(ClientPolicy.cleanTitle("King of Fighters, the: Challenge to Ultimate Battle").equals("The King of Fighters: Challenge to Ultimate Battle"), "Article before subtitle moved and capitalized");
        check(ClientPolicy.cleanTitle("Legend of Zelda, The - A Link to the Past").equals("The Legend of Zelda - A Link to the Past"), "Article before dash subtitle moved");
        check(ClientPolicy.cleanTitle("The King of Fighters").equals("The King of Fighters"), "Natural title unchanged");
        check(ClientPolicy.cleanTitle("Game, The Movie").equals("Game, The Movie"), "Ordinary comma phrase unchanged");
        check("http://192.168.1.25:8081".equals(ClientPolicy.discoveryAddress("MMON_SERVER_V1:8081", "192.168.1.25")), "Packet source and advertised port");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V1:0", "192.168.1.25") == null, "Zero port rejected");
        check("https://raw.githubusercontent.com/libretro-thumbnails/Philips_-_CD-i/HEAD/Named_Boxarts/Hotel%20Mario%20%28USA%29.png"
                .equals(ClientPolicy.libretroCoverUrl("CD-i", "/media/usb0/games/CD-i/Hotel Mario (USA).chd")), "libretro CD-i cover URL");
        check(ClientPolicy.libretroCoverUrl("SNES", "/g/Mario: Lost? (USA).sfc").endsWith("/Mario_%20Lost_%20%28USA%29.png"), "libretro replaces unsafe characters");
        check(ClientPolicy.libretroCoverUrl("Arcade", "/g/a.mra") == null, "Unmapped system has no libretro URL");
        check(ClientPolicy.discSystem("NEOGEO", "/games/NeoGeo-CD/Ryuuko no Ken 2 (World).chd").equals("NeoGeo-CD"), "Neo Geo core disc uses the CD pack");
        check(ClientPolicy.discSystem("NEOGEO", "/games/NEOGEO/x.zip/kof98.neo").equals("NEOGEO"), "Neo Geo cartridge keeps its pack");
        check(ClientPolicy.discSystem("TGFX16", "/g/PCE CD/Game (Japan).cue").equals("TGFX16-CD"), "TurboGrafx core disc uses the CD pack");
        check(ClientPolicy.nameVariants("Game (USA) (Rev 1) [!]").equals(java.util.Arrays.asList(
                "Game (USA) (Rev 1) [!]", "Game (USA) (Rev 1)", "Game (USA)", "Game")), "Tags stripped one at a time");
        check(ClientPolicy.nameVariants("Plain").equals(java.util.Arrays.asList("Plain")), "Untagged name has one variant");
        check(ClientPolicy.nameVariants("Nazo no Murasamejou T+Eng Spinner 8").contains("Nazo no Murasamejou"), "GoodTools translation credit dropped");
        check(ClientPolicy.nameVariants("Zelda (J) [T+Eng1.1_DvD]").contains("Zelda"), "Bracketed translation tag dropped");
        check(!ClientPolicy.nameVariants("Tetris").contains(""), "No empty variant");
        java.util.List<String> lr = ClientPolicy.libretroCoverUrls("CD-i", "/g/Paint School II (USA) (Rev 1).chd");
        check(lr.get(1).endsWith("/Named_Boxarts/Paint%20School%20II%20%28USA%29.png"), "libretro tries stripped names");
        check(lr.get(3).contains("/Named_Titles/") && lr.get(lr.size() - 1).contains("/Named_Snaps/"), "Title screens, then snaps, after box art");
        check(ClientPolicy.libretroRepo("Commodore 64").equals("Commodore_-_64"), "Non-pack system mapped by core name");
        check(ClientPolicy.libretroRepo("cdi").equals("Philips_-_CD-i"), "Core key cdi mapped");
        check(ClientPolicy.systemLogo("Philips CD-i").equals("cdi") && ClientPolicy.systemLogo("cdi").equals("cdi"), "CD-i logo key");
        check(ClientPolicy.systemLogo("tgfx16").equals("pcengine") && ClientPolicy.systemLogo("TurboGrafx-16/PC Engine").equals("pcengine"), "PC Engine logo key");
        check(ClientPolicy.systemLogo("Nintendo NES/Famicom").equals("nes") && ClientPolicy.systemLogo("Minimig").equals("amiga"), "Friendly and raw names map to logos");
        check(ClientPolicy.libretroRepo("WonderSwanColor").equals("Bandai_-_WonderSwan_Color"), "Pack folder mapped");
        check(ClientPolicy.libretroCoverUrl("CD-i", "") == null, "Missing path has no libretro URL");
        check(ClientPolicy.screenScraperSystem("CD-i") == 133 && ClientPolicy.screenScraperSystem("cdi") == 133, "ScreenScraper CD-i id");
        check(ClientPolicy.screenScraperSystem("Commodore 64") == 66 && ClientPolicy.screenScraperSystem("SNES") == 4, "ScreenScraper ids");
        check(ClientPolicy.screenScraperSystem("Unknown thing") == 0, "Unmapped ScreenScraper system");
        String[] login = {"dev", "dpw", "user", "p&w"};
        String info = ClientPolicy.screenScraperInfoUrl(login, 133, "Paint School II (USA) (Rev 1).chd", 64083770, "AD9CC969", "", "");
        check(info.startsWith("https://api.screenscraper.fr/api2/jeuInfos.php?devid=dev&devpassword=dpw"), "Info URL base");
        check(info.contains("sspassword=p%26w") && info.contains("romnom=Paint+School+II+%28USA%29+%28Rev+1%29.chd")
                && info.contains("romtaille=64083770") && info.contains("crc=AD9CC969") && !info.contains("md5="), "Info URL params");
        check(ClientPolicy.sameTitle("Paint School II (USA)", "Paint School 2".replace("2", "II")), "Same title ignores tags");
        check(!ClientPolicy.sameTitle("Paint School", "Paint School II"), "Different titles differ");
        check(ClientPolicy.screenScraperRegions("Game (Korea)").get(0).equals("kr"), "ROM region first");
        check(ClientPolicy.screenScraperRegions("Game (USA, Europe)").subList(0, 2).equals(java.util.Arrays.asList("us", "eu")), "Multiple regions in order");
        java.util.List<String[]> media = java.util.Arrays.asList(new String[]{"box-2D", "jp", "J2"},
                new String[]{"box-2D", "us", "U2"}, new String[]{"box-3D", "eu", "E3"});
        check("U2".equals(ClientPolicy.pickScreenScraperMedia(media, "box2d", ClientPolicy.screenScraperRegions("G (USA)"))), "2D by region");
        check("E3".equals(ClientPolicy.pickScreenScraperMedia(media, "box3d", ClientPolicy.screenScraperRegions("G (USA)"))), "3D falls back to any region");
        check(ClientPolicy.pickScreenScraperMedia(java.util.Collections.<String[]>emptyList(), "box2d", ClientPolicy.screenScraperRegions("G")) == null, "No media");
        check(ClientPolicy.decodeEntities("the &quot;Infanto Ray&quot; &amp; more &#39;x&#39;").equals("the \"Infanto Ray\" & more 'x'"), "HTML entities decoded");
        check(ClientPolicy.decodeEntities("AT&T").equals("AT&T"), "Bare ampersand kept");
        check(ClientPolicy.regionTag("Sinnaneun Susjanala 2 (Korea)").equals("Korea"), "Region tag");
        check(ClientPolicy.regionTag("Burn-Cycle (Disc 1) (The Game)").equals(""), "Disc tag is not a region");
        check(ClientPolicy.regionTag("Shock Troopers (set 1)").equals(""), "Arcade set is not a region");
        check(ClientPolicy.regionTag("Tetris").equals(""), "No tag");
        check(java.util.Arrays.equals(ClientPolicy.plateLines("Philips CD-i"), new String[]{"PHILIPS", "CD-i"}), "Maker split onto plate line");
        check(java.util.Arrays.equals(ClientPolicy.plateLines("Neo Geo"), new String[]{"", "Neo Geo"}), "Unknown maker kept whole");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V1:65536", "192.168.1.25") == null, "Out of range port rejected");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V2:8081", "192.168.1.25") == null, "Unknown protocol rejected");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V1:8081/path", "192.168.1.25") == null, "Extra content rejected");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V1:8081", "999.168.1.25") == null, "Invalid source rejected");
        System.out.println("Passed " + count + " client-policy checks.");
    }
}
