package fr.zazac1.customdimensions.client;

import com.google.gson.JsonObject;
import fr.zazac1.customdimensions.*;
import java.io.IOException;
import java.nio.file.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

/** Installation settings only. Never persisted in a library or game world. */
final class GuideSettings {
    private static final Path FILE=FabricLoader.getInstance().getConfigDir().resolve("customdimensions-guide.json");
    private static boolean offered,read,protectedFile;
    private static int stable;
    static String next="fresh";
    static boolean tabs;

    static void tick(Minecraft client) {
        if(offered)return;
        if(!(client.gui.screen() instanceof TitleScreen)||client.gui.overlay()!=null
                ||client.player!=null||client.getConnection()!=null){stable=0;return;}
        if(++stable<40)return;
        offered=true;
        load();
        if(!next.isEmpty())client.gui.setScreen(new DimensionHelpScreen(client.gui.screen(),true));
    }

    static void load(){
        if(read)return;
        read=true;
        if(!Files.exists(FILE))return;
        try(var stream=Files.newInputStream(FILE)){
            var bytes=stream.readNBytes(4097);
            if(bytes.length>4096)throw new IOException("Oversized preference");
            var data=StrictJson.object(bytes);
            if(!"1".equals(String.valueOf(data.get("version"))) || !data.getAsJsonPrimitive("next").isString()
                    || !data.getAsJsonPrimitive("tabs").isBoolean())throw new IOException("Unexpected guide format");
            String id=data.get("next").getAsString();
            if(!id.isEmpty()&&!id.equals("fresh")&&!WorkshopGuide.STEPS.contains(id))throw new IOException("Unknown guide step");
            next=id;
            tabs=data.get("tabs").getAsBoolean();
        }catch(IOException|RuntimeException invalid){
            protectedFile=true;
            next="";
            CustomDimensionsMod.LOGGER.warn("Guide settings unreadable. Original preserved.");
        }
    }

    static boolean save(String id,boolean separateTab){
        load();
        offered=true;
        if(protectedFile)return false;
        var data=new JsonObject();
        data.addProperty("version",1);data.addProperty("next",id);data.addProperty("tabs",separateTab);
        try{
            Files.createDirectories(FILE.getParent());
            Path tmp=Files.createTempFile(FILE.getParent(),"customdimensions-guide-",".tmp");
            try {
                Files.writeString(tmp,data.toString());
                try {Files.move(tmp,FILE,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException unsupported){Files.move(tmp,FILE,StandardCopyOption.REPLACE_EXISTING);}
            }finally{Files.deleteIfExists(tmp);}
            next=id;tabs=separateTab;return true;
        }catch(IOException|RuntimeException failure){
            CustomDimensionsMod.LOGGER.warn("Cannot save guide settings");
            return false;
        }
    }
    static boolean resume(){return !next.isEmpty()&&!next.equals("fresh");}
    private GuideSettings(){}
}
