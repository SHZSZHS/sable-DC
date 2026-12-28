// Adapted from AV150 transfer (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.transfer;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Independent switches. Reads user config once, never writes to the config. */
final class Profile {
    static final String MODE=read();
    static final boolean SUPPORT=MODE.contains("A"), STEAM=MODE.contains("B"), DRIVE=MODE.contains("C"), STEAM_SYNC=MODE.contains("D");
    private static String read(){
        try{
            Path p=net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("dc-transfer-147.txt");
            if(!Files.exists(p))return "ABCD";
            String v=Files.readString(p,StandardCharsets.UTF_8).replace("\uFEFF","").trim().toUpperCase(Locale.ROOT);
            if(Set.of("A","B","C","AB","AC","BC","ABC","D","ABD","ABCD","0").contains(v))return v;
        }catch(Exception ignored){}
        return "0";
    }
}
