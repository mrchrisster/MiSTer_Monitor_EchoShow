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
        check(ClientPolicy.wikiImageUrl("https://upload.wikimedia.org/wikipedia/en/6/65/Thayer%27s_Quest_cover.jpg?utm_source=en.wikipedia.org").equals("https://upload.wikimedia.org/wikipedia/en/6/65/Thayer%27s_Quest_cover.jpg"), "Wikipedia lead image without tracking query");
        check(ClientPolicy.wikiImageUrl("https://upload.wikimedia.org/wikipedia/commons/a/ab/Logo.svg").isEmpty(), "SVG lead image is not a cover");
        check(ClientPolicy.wikiImageUrl("https://example.com/x.jpg").isEmpty(), "Only Wikimedia images");
        check(ClientPolicy.wikiImageUrl(null).isEmpty(), "No lead image");
        check(ClientPolicy.gameSystem("", "maddog", true, "/media/fat/_Arcade/_Laserdisc Games/Mad Dog McCree (Singe test).mra").equals("Arcade"), "Laserdisc game without game_system is arcade");
        check(ClientPolicy.gameSystem("", "dlair", false, "/media/fat/_Arcade/Dragon's Lair.mra").equals("Arcade"), "An .mra path is arcade");
        check(ClientPolicy.gameSystem("", "SNES", false, "/media/fat/games/SNES/x.sfc").equals("SNES"), "Other cores keep core_raw");
        check(ClientPolicy.gameSystem("Sega Saturn", "maddog", true, "x.mra").equals("Sega Saturn"), "A reported game_system wins");
        check(ClientPolicy.discSystem("NEOGEO", "/games/NeoGeo-CD/Ryuuko no Ken 2 (World).chd").equals("NeoGeo-CD"), "Neo Geo core disc uses the CD pack");
        check(ClientPolicy.discSystem("NEOGEO", "/games/NEOGEO/x.zip/kof98.neo").equals("NEOGEO"), "Neo Geo cartridge keeps its pack");
        check(ClientPolicy.discSystem("TGFX16", "/g/PCE CD/Game (Japan).cue").equals("TGFX16-CD"), "TurboGrafx core disc uses the CD pack");
        check(ClientPolicy.nameVariants("Game (USA) (Rev 1) [!]").equals(java.util.Arrays.asList(
                "Game (USA) (Rev 1) [!]", "Game (USA) (Rev 1)", "Game (USA)", "Game")), "Tags stripped one at a time");
        check(ClientPolicy.nameVariants("Plain").equals(java.util.Arrays.asList("Plain")), "Untagged name has one variant");
        check(ClientPolicy.nameVariants("Nazo no Murasamejou T+Eng Spinner 8").contains("Nazo no Murasamejou"), "GoodTools translation credit dropped");
        check(ClientPolicy.nameVariants("Zelda (J) [T+Eng1.1_DvD]").contains("Zelda"), "Bracketed translation tag dropped");
        check(!ClientPolicy.nameVariants("Tetris").contains(""), "No empty variant");
        check(ClientPolicy.nameVariants("Battle Blues - Translated (Korea)").contains("Battle Blues (Korea)"), "Dash translation note dropped for covers");
        check(ClientPolicy.cleanTitle("Battle Blues - Translated (Korea)").equals("Battle Blues") && ClientPolicy.cleanTitle("Brigandine - Grand Edition (Japan)").equals("Brigandine - Grand Edition"), "Dash translation note dropped from titles");
        java.util.List<String> lr = ClientPolicy.libretroCoverUrls("CD-i", "/g/Paint School II (USA) (Rev 1).chd");
        check(lr.get(1).endsWith("/Named_Boxarts/Paint%20School%20II%20%28USA%29.png"), "libretro tries stripped names");
        check(lr.get(3).contains("/Named_Titles/") && lr.get(lr.size() - 1).contains("/Named_Snaps/"), "Title screens, then snaps, after box art");
        check(ClientPolicy.libretroRepo("Commodore 64").equals("Commodore_-_64"), "Non-pack system mapped by core name");
        check(ClientPolicy.libretroRepo("cdi").equals("Philips_-_CD-i"), "Core key cdi mapped");
        check(ClientPolicy.libretroNeedsTitleIndex("Sharp_-_X68000") && ClientPolicy.libretroRepo("x68k").equals("Sharp_-_X68000"), "X68000 covers use the title list");
        check("Pro Yakkyuu World Stadium (1990)(SPS)(Disk 1 of 2)(Disk A)".equals(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList(
                "Pro Yakkyuu World Stadium (1990)(SPS)(Disk 1 of 2)(Disk A)", "Pro Wrestling (1990)(Human)"), "Pro Yakkyuu World Stadium")), "X68000 TOSEC title match");
        java.util.Map<String, String[]> lb = ClientPolicy.gameTable("# header\nCelia\tCelia\t1993\tPuzzle\tB-Cat Software\tr2_c6.jpg\tbox\td6.png\tA puzzle game.\nNova\tNova\t\t\t\t\t\t\t\n");
        String[] celia = ClientPolicy.titleEntry(lb, "celia");
        check(celia != null && celia[0].equals("Celia") && celia[4].equals("r2_c6.jpg") && celia[7].equals("A puzzle game."), "LaunchBox table row");
        check(ClientPolicy.titleEntry(lb, "Nova")[4].isEmpty() && ClientPolicy.titleEntry(lb, "Bomberman") == null, "LaunchBox table empty fields and misses");
        check("https://images.launchbox-app.com/r2_c6.jpg".equals(ClientPolicy.launchBoxImageUrl("r2_c6.jpg"))
                && ClientPolicy.launchBoxImageUrl("../x.jpg") == null && ClientPolicy.launchBoxImageUrl("") == null, "LaunchBox image URL");
        check(ClientPolicy.hasGameTable("Sharp X68000") && ClientPolicy.hasGameTable("x68k") && !ClientPolicy.hasGameTable("Commodore Amiga"), "X68000 uses the LaunchBox table");
        check(ClientPolicy.systemLogo("X68000").equals("x68000") && ClientPolicy.systemLogo("Sharp X68000").equals("x68000"), "X68000 logo key");
        check(ClientPolicy.systemLogo("3DO").equals("3do") && ClientPolicy.systemLogo("Atari Jaguar").equals("jaguar") && ClientPolicy.systemLogo("SG-1000").equals("sg1000"), "3DO, Jaguar and SG-1000 logo keys");
        check(ClientPolicy.systemLogo("NeoGeoPocket-Color").equals("ngpc") && ClientPolicy.systemLogo("NeoGeoPocket").equals("ngp") && ClientPolicy.systemLogo("WonderSwan Color").equals("wonderswancolor"), "Handheld logo keys");
        check(ClientPolicy.systemLogo("msx2").equals("msx") && ClientPolicy.systemLogo("Satellaview").equals("snes") && ClientPolicy.systemLogo("SGB").equals("gb") && ClientPolicy.systemLogo("Videopac").equals("odyssey2"), "Shared logo keys");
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
        check(ClientPolicy.regionTag("Rody Noel (OCS)[fr]").equals("") && ClientPolicy.regionTag("Banshee (AGA)[en]").equals(""), "Chipset tag is not a region");
        check(ClientPolicy.regionTag("Shock Troopers (set 1)").equals(""), "Arcade set is not a region");
        check(ClientPolicy.regionTag("Tetris").equals(""), "No tag");
        check(java.util.Arrays.equals(ClientPolicy.plateLines("Philips CD-i"), new String[]{"PHILIPS", "CD-i"}), "Maker split onto plate line");
        check(java.util.Arrays.equals(ClientPolicy.plateLines("Neo Geo"), new String[]{"", "Neo Geo"}), "Unknown maker kept whole");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V1:65536", "192.168.1.25") == null, "Out of range port rejected");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V2:8081", "192.168.1.25") == null, "Unknown protocol rejected");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V1:8081/path", "192.168.1.25") == null, "Extra content rejected");
        check(ClientPolicy.discoveryAddress("MMON_SERVER_V1:8081", "999.168.1.25") == null, "Invalid source rejected");
        check("Shadow Man (USA)".equals(ClientPolicy.withoutListNumber("057 Shadow Man (USA)",
                "/media/usb0/games/N64/4 Game Series Collections/Best-Of Lists/Top 100 List - GameFAQs.com/057 Shadow Man (USA).z64")), "List rank dropped");
        check("007 - NightFire (USA)".equals(ClientPolicy.withoutListNumber("007 - NightFire (USA)",
                "/media/usb0/games/GBA/1 USA - 0-9/007 - NightFire (USA).gba")), "Real number title kept");
        check("1942".equals(ClientPolicy.withoutListNumber("1942", "/games/Top 10 List/1942.nes")), "Bare number kept");
        java.util.List<String> dos =java.util.Arrays.asList("Disney's Aladdin", "Ultima IV_ Quest of the Avatar",
                "Dig, The", "WarCraft_ Orcs and Humans", "Abuse (1996)", "Abuse", "Sid Meier's Civilization (1991)", "Doom II");
        check("Disney's Aladdin".equals(ClientPolicy.bestLibretroTitle(dos, "Aladdin")), "DOS possessive title");
        check(ClientPolicy.wikiAccepts("Might and Magic IV - Clouds of Xeen", "Might and Magic IV: Clouds of Xeen", "1992 video game"), "Wiki title with subtitle");
        check("Might and Magic_ Book 1".equals(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList("Might and Magic_ Book 1", "Might and Magic 2_ Gates to Another World"),
                "Might and Magic Book One - The Secret of the Inner Sanctum")), "Number word matches digit");
        check(ClientPolicy.wikiAccepts("Colonization","Sid Meier's Colonization", "1994 video game"), "Wiki possessive credit");
        check(!ClientPolicy.wikiAccepts("Colonization", "Sid Meier's Civilization", "1991 video game"), "Wiki possessive other game");
        check("Secret of Monkey Island, The (Europe)".equals(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList(
                "Secret of Monkey Island, The (Europe)", "Secret of Monkey Island, The (Europe) (v1.2)", "Monkey Island 2 - LeChuck's Revenge (Europe)"),
                "Monkey Island")), "Unique title ending with the name");
        check(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList("Secret of Monkey Island, The", "Curse of Monkey Island, The"),
                "Monkey Island") == null, "Several titles ending with the name: no guess");
        check(!ClientPolicy.wikiAccepts("Monkey Island", "Monkey Island", "Video game series"), "Wiki series rejected");
        java.util.Map<String, String[]> table = ClientPolicy.titleTable("# header\tx\ty\r\nMonkey Island (OCS)[en]\tThe Secret of Monkey Island\tSecret of Monkey Island, The (Europe)\nbad line\n");
        check("The Secret of Monkey Island".equals(ClientPolicy.titleEntry(table, "Monkey Island (OCS)[en]")[0])
                && "Secret of Monkey Island, The (Europe)".equals(ClientPolicy.titleEntry(table, "monkey island (ocs)[en]")[1])
                && ClientPolicy.titleEntry(table, "Monkey Island 2 (OCS)[en]") == null && ClientPolicy.titleEntry(table, "# header") == null, "Title table");
        java.util.List<String> gooch =java.util.Arrays.asList("Graham Gooch World Class Cricket",
                "Graham Gooch World Class Cricket - Test Match Special Edition", "Graham Gooch's Second Innings");
        check("Graham Gooch World Class Cricket".equals(ClientPolicy.bestLibretroTitle(gooch, "Graham Gooch WCC (OCS)[en]")), "Abbreviation spelled out");
        check(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList("Super Wonder Boy", "Super World Bowling"), "Super WB") == null, "Ambiguous abbreviation: no guess");
        check(ClientPolicy.wikiAccepts("Elder Scrolls II","The Elder Scrolls II: Daggerfall", "1996 video game"), "Wiki main title");
        check(!ClientPolicy.wikiAccepts("Legend of Kyrandia - Book 2", "The Legend of Kyrandia", "1992 video game"), "Wiki sequel number required");
        check(!ClientPolicy.wikiAccepts("Dune", "Dune (novel)", "1965 novel by Frank Herbert"), "Wiki non-game rejected");
        check(ClientPolicy.wikiAccepts("Dune", "Dune (video game)", "1992 video game"), "Wiki disambiguated title");
        check("1991".equals(ClientPolicy.wikiYear("1991 video game")) && ClientPolicy.wikiYear("video game").isEmpty(), "Wiki year");
        String lead = "Gateway to the Savage Frontier is a role-playing video game in the Gold Box series. It was developed by Beyond Software and published in 1991.";
        check("Role-playing".equals(ClientPolicy.wikiGenre(lead)), "Wiki genre");
        check("Beyond Software".equals(ClientPolicy.wikiDeveloper(lead)), "Wiki developer");
        check("Point-and-click adventure".equals(ClientPolicy.wikiGenre("The Legend of Kyrandia is a point-and-click adventure game developed by Westwood Studios and published by Virgin Games.")), "Wiki longest genre");
        check("Westwood Studios".equals(ClientPolicy.wikiDeveloper("X is a game developed by Westwood Studios and published by Virgin Games.")), "Wiki developer before publisher");
        check("Ultima IV_ Quest of the Avatar".equals(ClientPolicy.bestLibretroTitle(dos, "Ultima IV")), "DOS subtitle dropped");
        check("Dig, The".equals(ClientPolicy.bestLibretroTitle(dos, "The Dig")), "DOS article moved");
        check("WarCraft_ Orcs and Humans".equals(ClientPolicy.bestLibretroTitle(dos, "Warcraft - Orcs and Humans")), "DOS separators");
        check("Abuse".equals(ClientPolicy.bestLibretroTitle(dos, "abuse")), "DOS untagged preferred");
        check("Sid Meier's Civilization (1991)".equals(ClientPolicy.bestLibretroTitle(dos, "Civilization")), "DOS tagged owner");
        check(ClientPolicy.bestLibretroTitle(dos, "Doom") == null, "DOS no loose prefix match");
        check("Might and Magic 4_ Clouds of Xeen".equals(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList(
                "Might and Magic 4_ Clouds of Xeen", "Might and Magic 5_ Darkside of Xeen"), "Might and Magic IV - Clouds of Xeen")), "Roman numeral sequel");
        check("Zork I_ The Great Underground Empire".equals(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList(
                "Zork I_ The Great Underground Empire", "Zork II"), "Zork I")), "Trailing I kept as a numeral");
        check("X-COM- UFO Defense".equals(ClientPolicy.bestLibretroTitle(java.util.Arrays.asList("X-COM- UFO Defense"), "X-COM - UFO Defense")), "Leading X stays a letter");
        check("DOS".equals(ClientPolicy.libretroRepo("PC Dos")) && "dos".equals(ClientPolicy.systemLogo("AO486")), "DOS system mapping");
        String tree = "{\"tree\":[{\"path\":\"Named_Boxarts\",\"mode\":\"040000\",\"type\":\"tree\",\"sha\":\"0123456789abcdef0123456789abcdef01234567\"},"
                + "{\"path\":\"Named_Snaps\",\"type\":\"tree\",\"sha\":\"ffffffffffffffffffffffffffffffffffffffff\"}]}";
        check("0123456789abcdef0123456789abcdef01234567".equals(ClientPolicy.gitTreeSha(tree, "Named_Boxarts")), "Tree folder sha");
        check(ClientPolicy.gitTreeImages("{\"tree\":[{\"path\":\"Disney's Aladdin.png\"},{\"path\":\"Say \\\"Hi\\\".png\"},{\"path\":\"x.txt\"}]}")
                .equals(java.util.Arrays.asList("Disney's Aladdin", "Say \"Hi\"")), "Tree image names");
        System.out.println("Passed " + count + " client-policy checks.");
    }
}
