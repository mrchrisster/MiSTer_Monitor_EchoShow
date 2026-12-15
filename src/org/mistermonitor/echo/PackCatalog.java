package org.mistermonitor.echo;

import java.net.URLEncoder;
import java.util.*;

/** Published pack metadata and conservative name-based ROM resolution. */
public final class PackCatalog {
    public static final class Game {
        public final String key, name, year, genre, developer, description;
        /** Cover or flyer from another source (the Wikipedia article's lead image); empty for pack games. */
        public final String image;
        Game(String[] row, String description) { this(row, description, ""); }
        Game(String[] row, String description, String image) {
            this.image = image == null ? "" : image;
            key=row[0]; name=ClientPolicy.decodeEntities(row[1]); year=row[2];
            genre=ClientPolicy.decodeEntities(row[3]); developer=ClientPolicy.decodeEntities(row[4]);
            this.description=ClientPolicy.decodeEntities(description);
        }
        /** Details from another source (Wikipedia) for a game outside the packs. */
        public static Game of(String name,String year,String genre,String developer,String description) {
            return of(name,year,genre,developer,description,"");
        }
        public static Game of(String name,String year,String genre,String developer,String description,String image) {
            return new Game(new String[]{"",name,year,genre,developer},description,image);
        }
    }
    private final Map<String,String> exact = new HashMap<>(), bare = new HashMap<>();
    private final Map<String,Game> games = new HashMap<>();
    private final Set<String> ambiguous = new HashSet<>();
    private final Map<String,Set<String>> candidates = new HashMap<>();
    private final Map<String,String> byCrc = new HashMap<>();

    public PackCatalog(String index, String metadata, String descriptions) {
        Map<String,String> synopsis = new HashMap<>();
        for (String line : descriptions.split("\\r?\\n")) {
            String[] row=line.split("\\t",2);
            if (row.length==2 && !line.startsWith("#")) synopsis.put(row[0].toLowerCase(Locale.ROOT),row[1]);
        }
        for (String line : metadata.split("\\r?\\n")) {
            String[] row=line.split("\\t",-1);
            if (row.length<6 || line.startsWith("#")) continue;
            Game game=new Game(row,synopsis.getOrDefault(row[0].toLowerCase(Locale.ROOT),""));
            games.put(row[0].toLowerCase(Locale.ROOT),game);
            exact.put(row[0].toLowerCase(Locale.ROOT),row[0]);
            addBare(row[0],row[0]); addBare(row[1],row[0]);
        }
        for (String line : index.split("\\r?\\n")) {
            String[] row=line.split("\\t",-1);
            if(row.length<4 || line.startsWith("#"))continue;
            exact.put(row[0].toLowerCase(Locale.ROOT),row[3]);
            if(row[1].matches("[0-9a-fA-F]{8}"))byCrc.put(row[1].toLowerCase(Locale.ROOT),row[3]);
            addBare(row[0],row[3]);
        }
    }
    private static String normalized(String value) {
        // A leading article is dropped so "King of Fighters '99" meets "King of Fighters '99, The".
        return ClientPolicy.cleanTitle(value).toLowerCase(Locale.ROOT).replaceFirst("^(the|an|a)\\s+", "")
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }
    private void addBare(String name,String key) {
        String value=normalized(name), old=bare.get(value);
        candidates.computeIfAbsent(value,k->new HashSet<>()).add(key);
        if(old!=null && !old.equalsIgnoreCase(key))ambiguous.add(value);
        else bare.put(value,key);
    }
    public Game resolve(String name,String path) { return resolve(name,path,""); }

    /** As resolve(name, path), but a ROM CRC from the server (when known) is tried first: it is exact. */
    public Game resolve(String name,String path,String crc) {
        if(crc!=null && !crc.isEmpty()) {
            String key=byCrc.get(crc.toLowerCase(Locale.ROOT));
            if(key!=null && games.containsKey(key.toLowerCase(Locale.ROOT)))return games.get(key.toLowerCase(Locale.ROOT));
        }
        String file=path.replace('\\','/'); file=file.substring(file.lastIndexOf('/')+1);
        file=file.replaceFirst("(?i)\\.(zip|mra|chd|cue|bin|iso|nes|fds|sfc|smc|gb|gbc|gba|md|gen|smd|sms|gg|pce|sgx|32x|a26|a78|lnx|ngp|ngc|ws|wsc|col|int|vec|n64|z64|v64|rom|neo)$", "");
        for(String value:new String[]{file,name}) {
            String key=exact.get(value.toLowerCase(Locale.ROOT));
            if(key!=null && games.containsKey(key.toLowerCase(Locale.ROOT)))return games.get(key.toLowerCase(Locale.ROOT));
        }
        // Neo Geo and arcade names end in their romset id, e.g. "Shock Troopers (set 1) (shocktro)";
        // the packs key those games by that id, which is exact where the title alone can be ambiguous.
        for(String value:new String[]{name,file}) {
            java.util.regex.Matcher tag=java.util.regex.Pattern.compile("\\(([a-z0-9_]{2,16})\\)\\s*$").matcher(value);
            if(tag.find() && games.containsKey(tag.group(1)))return games.get(tag.group(1));
        }
        // Fallback: drop trailing tags one at a time ("[!]", "(Rev 1)", "(Disc 2)") and retry exact names.
        for(String value:new String[]{file,name})
            for(String variant:ClientPolicy.nameVariants(value)) {
                String key=exact.get(variant.toLowerCase(Locale.ROOT));
                if(key!=null && games.containsKey(key.toLowerCase(Locale.ROOT)))return games.get(key.toLowerCase(Locale.ROOT));
            }
        for(String value:new String[]{name,file})
            for(String variant:ClientPolicy.nameVariants(value)) {
                String normalized=normalized(variant);
                if(normalized.isEmpty())continue;
                if(ambiguous.contains(normalized)) {
                    // Several regional entries share this title: accept only the one whose tags match the ROM's.
                    Game match=byTags(candidates.get(normalized),value);
                    if(match!=null)return match;
                    continue;
                }
                String key=bare.get(normalized);
                if(key!=null && games.containsKey(key.toLowerCase(Locale.ROOT)))return games.get(key.toLowerCase(Locale.ROOT));
            }
        // Last resort for MAME-style clones and hacks: "kof99ka" -> parent "kof99", "mslug3b6" -> "mslug3".
        for(String value:new String[]{name,file}) {
            java.util.regex.Matcher tag=java.util.regex.Pattern.compile("\\(([a-z0-9_]{4,16})\\)\\s*$").matcher(value);
            if(!tag.find())continue;
            String id=tag.group(1);
            for(int n=id.length()-1;n>=4;n--)if(games.containsKey(id.substring(0,n)))return games.get(id.substring(0,n));
        }
        return null;
    }
    private static Set<String> tags(String value) {
        Set<String> out=new HashSet<>();
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("[(\\[]([^)\\]]+)[)\\]]").matcher(value.toLowerCase(Locale.ROOT));
        while(m.find())for(String part:m.group(1).split(",\\s*"))out.add(part.trim());
        return out;
    }
    private Game byTags(Set<String> keys,String value) {
        if(keys==null)return null;
        Set<String> wanted=tags(value);
        if(wanted.isEmpty())return null;
        Game found=null;
        for(String key:keys) {
            Set<String> have=tags(key); have.retainAll(wanted);
            if(have.isEmpty()||!games.containsKey(key.toLowerCase(Locale.ROOT)))continue;
            if(found!=null && found!=games.get(key.toLowerCase(Locale.ROOT)))return null; // still ambiguous: do not guess
            found=games.get(key.toLowerCase(Locale.ROOT));
        }
        return found;
    }
    public static String base(String system,String style) {
        String group=group(system);
        if(group.isEmpty())return "";
        if(!style.equals("box2d")&&!style.equals("box3d"))throw new IllegalArgumentException("Unsupported cover style");
        return "https://raw.githubusercontent.com/chipster6502/artworkdb-"+group+"/media-"+style+"/docs/"+system+"/Artwork/";
    }
    public static String coverUrl(String system,String style,String key) {
        try { return base(system,style)+URLEncoder.encode(key,"UTF-8").replace("+","%20")+".jpg"; }
        catch(java.io.UnsupportedEncodingException impossible){throw new IllegalStateException(impossible);}
    }
    public static String system(String raw) {
        String name=raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        for(String folder:SYSTEMS)if(folder.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "").equals(name))return folder;
        String logo=ClientPolicy.systemLogo(raw);
        switch(logo){
            case "gb":case "nintendogameboy":return "GAMEBOY";
            case "nintendogameboycolor":return "GBC";
            case "nintendogameboyadvance":return "GBA";
            case "nintendonesfamicom":return "NES";
            case "supernintendosuperfamicom":return "SNES";
            case "megadrive":case "segagenesismegadrive":return "Genesis";
            case "mastersystem":return "SMS";
            case "neogeo":return "NEOGEO";
            case "neogeocd":return "NeoGeo-CD";
            case "psx":return "PSX";
            case "pcengine":case "turbografx16pcengine":return "TGFX16";
            case "gbc":return "GBC";
            case "gba":return "GBA";
            case "saturn":return "Saturn";
            case "gamegear":return "GameGear";
            case "segacd":return "MegaCD";
            case "sega32x":return "S32X";
            case "n64":return "N64";
            case "snes":return "SNES";
            case "nes":return "NES";
            default:return "";
        }
    }
    private static final String[] SYSTEMS={"3DO","ATARI5200","ATARI7800","AmigaCD32","Arcade","Atari2600","AtariLynx","CD-i","Coleco","FDS","GAMEBOY","GBA","GBC","GameGear","Genesis","Intellivision","Jaguar","MegaCD","N64","NEOGEO","NES","NeoGeo-CD","NeoGeoPocket","NeoGeoPocket-Color","ODYSSEY2","PSX","S32X","SG-1000","SMS","SNES","Satellaview","Saturn","SuperGrafx","TGFX16","TGFX16-CD","VECTREX","VirtualBoy","WonderSwan","WonderSwanColor"};
    private static String group(String system) {
        switch(system){
            case "ATARI5200":case "ATARI7800":case "Atari2600":case "AtariLynx":case "Jaguar":return "atari";
            case "FDS":case "N64":case "NES":case "SNES":case "Satellaview":return "nintendo-consoles";
            case "GAMEBOY":case "GBA":case "GBC":return "nintendo-handhelds";
            case "GameGear":case "Genesis":case "MegaCD":case "S32X":case "SG-1000":case "SMS":case "Saturn":return "sega";
            case "NEOGEO":case "NeoGeo-CD":case "NeoGeoPocket":case "NeoGeoPocket-Color":return "snk";
            case "PSX":return "sony";
            case "Arcade":return "arcade";
            case "SuperGrafx":case "TGFX16":case "TGFX16-CD":return "nec";
            default:for(String folder:SYSTEMS)if(folder.equals(system))return "misc";return "";
        }
    }
}
