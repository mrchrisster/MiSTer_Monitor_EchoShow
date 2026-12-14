import org.mistermonitor.echo.PackCatalog;
public final class PackCatalogTest {
    private static int count;
    private static void check(boolean condition, String message) { count++; if(!condition)throw new AssertionError(message); }
    public static void main(String[] args) {
        String metadata="#key\tname\tyear\tgenre\tdeveloper\tplayers\n"
            +"RPG (Japan) (Disc 1)\tA Very Long RPG Title\t2002\tRole Playing Game\tStudio\t1\n"
            +"Game (USA)\tGame\t1991\tAction\tCompany\t2\n"
            +"Game (Japan)\tGame\t1992\tAction\tOther Company\t2\n";
        String index="#name\tcrc\tsize\tkey\nRPG (Japan) (Disc 2)\t\t\tRPG (Japan) (Disc 1)\n";
        PackCatalog catalog=new PackCatalog(index,metadata,"RPG (Japan) (Disc 1)\tA story about demons.\n");
        PackCatalog.Game game=catalog.resolve("RPG (Japan) (Disc 2)","");
        check(game!=null&&game.key.equals("RPG (Japan) (Disc 1)"),"Index resolves disc variants");
        check(game.year.equals("2002")&&game.developer.equals("Studio"),"Metadata fields parsed");
        check(game.description.equals("A story about demons."),"Description joined by key");
        check(catalog.resolve("A Very Long RPG Title","")!=null,"Preferred display title resolves");
        check(catalog.resolve("Game","")==null,"Ambiguous region titles must not guess");
        check(catalog.resolve("Game (USA)","").year.equals("1991"),"Exact region retained");
        check(catalog.resolve("Game (USA) (Rev 1) [!]","")!=null&&catalog.resolve("Game (USA) (Rev 1) [!]","").year.equals("1991"),"Extra flags stripped to find the game");
        check(catalog.resolve("Game (Japan, Korea)","")!=null&&catalog.resolve("Game (Japan, Korea)","").year.equals("1992"),"Shared region tag picks among ambiguous titles");
        check(catalog.resolve("Game (Europe)","")==null,"No matching region still does not guess");
        check(catalog.resolve("Wrong display title","/games/PSX/RPG (Japan) (Disc 2).chd")!=null,"ROM path resolves when display name differs");
        check(catalog.resolve("Missing game","")==null,"Unknown title does not invent metadata");
        check(new PackCatalog("","bad row", "").resolve("bad row","")==null,"Malformed row ignored");
        PackCatalog neo=new PackCatalog("#n\tc\ts\tk\nShock Troopers\t\t\tshocktro\nShock Troopers (shocktr2)\t\t\tshocktr2\n",
            "shocktro\tShock Troopers\t1997\tShooter\tSaurus\t1-2\nshocktr2\tShock Troopers : 2nd Squad\t1999\tShooter\tSaurus\t1-2\n","");
        PackCatalog.Game troopers=neo.resolve("Shock Troopers (set 1) (shocktro)","/g/NEOGEO/x.zip/Shock Troopers (set 1) (shocktro).neo");
        check(troopers!=null&&troopers.year.equals("1997"),"Romset id in the name resolves an ambiguous title");
        PackCatalog kof=new PackCatalog("#n\tc\ts\tk\nKing of Fighters '99, The\t\t\tkof99\n",
            "kof99\tThe King of Fighters '99 : Millennium Battle\t1999\tFighting\tSNK\t1-2\n","");
        check(kof.resolve("King of Fighters '99 (Hack) (kof99ka)","")!=null,"Hack resolves through title without leading article");
        check(kof.resolve("Something Else (Hack) (kof99ka)","").key.equals("kof99"),"Clone romset id falls back to its parent");
        check(kof.resolve("Other (zzzz9)","")==null,"Unknown romset id does not guess");
        PackCatalog fds=new PackCatalog("#n\tc\ts\tk\nNazo no Murasamejou (Japan)\t9a523757\t131000\tNazo no Murasamejou (Japan)\n",
            "Nazo no Murasamejou (Japan)\tNazo no Murasamejou\t1986\tAdventure\tNintendo\t1\n","");
        check(fds.resolve("Nazo no Murasamejou T+Eng Spinner 8","/g/FDS/Nazo no Murasamejou T+Eng Spinner 8.fds")!=null,"Translation credit stripped to find the original");
        check(fds.resolve("Totally renamed","/g/x.fds","9A523757")!=null,"ROM CRC from the server resolves a renamed file");
        check(PackCatalog.system("GAMEBOY").equals("GAMEBOY"),"Canonical folder retained");
        check(PackCatalog.system("Arcade").equals("Arcade"),"Arcade folder (Laserdisc games map to it)");
        check(PackCatalog.system("Sony PlayStation").equals("PSX"),"PSX friendly system alias");
        check(PackCatalog.system("Nintendo NES/Famicom").equals("NES"),"NES friendly system alias");
        check(PackCatalog.system("Unsupported core").isEmpty(),"Unpublished system uses local fallback");
        check(PackCatalog.coverUrl("PSX","box3d","A Game & More (Japan)").endsWith("A%20Game%20%26%20More%20%28Japan%29.jpg"),"Cover key URL encoded");
        check(PackCatalog.base("PSX","box2d").contains("artworkdb-sony/media-box2d"),"2D style uses correct repository");
        check(!PackCatalog.coverUrl("PSX","box3d","Game").equals(PackCatalog.coverUrl("PSX","box2d","Game")),"Styles request different images");
        System.out.println("Passed "+count+" pack-catalog checks.");
    }
}
