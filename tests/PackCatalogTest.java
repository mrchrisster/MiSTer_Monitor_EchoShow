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
        check(catalog.resolve("Wrong display title","/games/PSX/RPG (Japan) (Disc 2).chd")!=null,"ROM path resolves when display name differs");
        check(catalog.resolve("Missing game","")==null,"Unknown title does not invent metadata");
        check(new PackCatalog("","bad row", "").resolve("bad row","")==null,"Malformed row ignored");
        check(PackCatalog.system("GAMEBOY").equals("GAMEBOY"),"Canonical folder retained");
        check(PackCatalog.system("Sony PlayStation").equals("PSX"),"PSX friendly system alias");
        check(PackCatalog.system("Nintendo NES/Famicom").equals("NES"),"NES friendly system alias");
        check(PackCatalog.system("Unsupported core").isEmpty(),"Unpublished system uses local fallback");
        check(PackCatalog.coverUrl("PSX","box3d","A Game & More (Japan)").endsWith("A%20Game%20%26%20More%20%28Japan%29.jpg"),"Cover key URL encoded");
        check(PackCatalog.base("PSX","box2d").contains("artworkdb-sony/media-box2d"),"2D style uses correct repository");
        check(!PackCatalog.coverUrl("PSX","box3d","Game").equals(PackCatalog.coverUrl("PSX","box2d","Game")),"Styles request different images");
        System.out.println("Passed "+count+" pack-catalog checks.");
    }
}
