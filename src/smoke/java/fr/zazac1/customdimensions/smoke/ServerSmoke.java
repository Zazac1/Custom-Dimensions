package fr.zazac1.customdimensions.smoke;

import java.nio.file.Files;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class ServerSmoke implements ModInitializer {
    private boolean started;
    private boolean checked;
    private int settlingTicks;
    private java.util.concurrent.CompletableFuture<Void> reload;
    private int reloadTicks;
    private int startupTicks;
    @Override public void onInitialize() {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.SERVER) return;
        Thread.ofPlatform().daemon(true).name("cd-smoke-watchdog").start(()->{
            try{Thread.sleep(180_000);Files.writeString(FabricLoader.getInstance().getGameDir().resolve("smoke-result.json"),"{\"status\":\"FAIL\",\"error\":\"Server validation watchdog exceeded\"}");}
            catch(Exception e){e.printStackTrace();}finally{Runtime.getRuntime().halt(70);}
        });
        if(Boolean.getBoolean("customdimensions.generationValidation"))GenerationChecks.prepare();
        ServerLifecycleEvents.SERVER_STARTED.register(server -> started = true);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if(!started)return;
            if(checked && reload==null){if(++settlingTicks>=100)server.halt(false);return;}
            try {
                if(reload!=null){
                    if(++reloadTicks>800)throw new AssertionError("Resource reload timeout");
                    if(reload.isDone()){
                        reload.join();
                        if(GenerationChecks.afterReload(server))reload=null;
                    }
                    return;
                }
                // This listener can run before the mod's END_SERVER_TICK capture listener.
                if (Boolean.getBoolean("customdimensions.generationValidation") && startupTicks++ == 0) return;
                checked = true;
                if (!FabricLoader.getInstance().isModLoaded("customdimensions")) throw new AssertionError("Production mod absent");
                if(Boolean.getBoolean("customdimensions.generationValidation")){
                    GenerationChecks.check(server);
                    reload=server.reloadResources(java.util.List.copyOf(server.getPackRepository().getSelectedIds()));
                    return;
                }
                Files.writeString(FabricLoader.getInstance().getGameDir().resolve("smoke-result.json"),
                        "{\"status\":\"PASS\",\"check\":\"dedicated-server-started-without-client-classes\"}\n");
            } catch (Throwable error) {
                reload=null;
                error.printStackTrace();
                try{Files.writeString(FabricLoader.getInstance().getGameDir().resolve("smoke-result.json"),new com.google.gson.Gson().toJson(java.util.Map.of("status","FAIL","error",error.toString())));}catch(Exception failed){throw new IllegalStateException(failed);}
            }
            // Allow native chunk tickets and pending generation work to settle before shutdown.
        });
    }
}
