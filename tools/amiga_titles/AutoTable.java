import org.mistermonitor.echo.ClientPolicy;
import java.nio.file.*; import java.util.*;
/** "SAM name<TAB>libretro title" for every name the app's own rules match. */
public class AutoTable { public static void main(String[] a) throws Exception {
  List<String> t = ClientPolicy.gitTreeImages(new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8"));
  StringBuilder out = new StringBuilder(); StringBuilder miss = new StringBuilder();
  for (String line : Files.readAllLines(Paths.get(a[1]))) {
    String name = line.trim();
    if (name.isEmpty()) continue;
    String r = ClientPolicy.bestLibretroTitle(t, ClientPolicy.cleanTitle(name));
    if (r != null) out.append(name).append('\t').append(r).append('\n'); else miss.append(name).append('\n');
  }
  Files.write(Paths.get(a[2]), out.toString().getBytes("UTF-8"));
  Files.write(Paths.get(a[3]), miss.toString().getBytes("UTF-8"));
}}
