package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.components.*;
import net.minecraft.network.chat.Component;

/** User-triggered, target-scoped transfers. No file is ever extracted into a world. */
final class ProjectFilesScreen extends WorkbenchScreen {
    private final HomeScreen home;
    private final ProjectWorkspace work;
    private final boolean adding;
    private Path out;

    ProjectFilesScreen(HomeScreen home,boolean adding) {
        super(tr(adding?"import":"export"));
        this.home=home;
        this.adding=adding;
        work=home.workspace();
    }

    private static Component tr(String id,Object... args) {
        return Component.translatable("customdimensions.files."+id,args);
    }

    @Override protected void init(){
        out=minecraft.gameDirectory.toPath().resolve("exports/customdimensions");
        if(adding)imports();else exports();
    }

    private void exports(){
        int x=width/2-150,y=height/2-76;
        if(home.width!=width || home.height!=height)home.resize(width,height);
        int size;
        try {size=work.list().size();}
        catch(IOException | RuntimeException error){size=-1;}
        Component info=size<0?tr("broken"):size==0?tr("empty"):tr("count",size);
        addRenderableOnly((g,mx,my,dt)->{
            home.extractRenderState(g,-100,-100,dt);
            g.nextStratum();
            g.fill(0,0,width,height,0x99000000);
            g.fill(x,y,x+300,y+152,0xFF171B20);
            g.outline(x,y,300,152,0xFF7F8B92);
            g.centeredText(font,title,width/2,y+11,ScreenStyle.TEXT);
            g.centeredText(font,info,width/2,y+26,ScreenStyle.MUTED);
        });
        for(int i=0;i<2;i++){
            boolean json=i==0;
            addRenderableWidget(Button.builder(tr(json?"share":"pack"),b->write(json))
                    .tooltip(Tooltip.create(tr(json?"share_hint":"pack_hint")))
                    .bounds(x+20,y+42+i*30,260,22).build()).active=size>0;
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"),b->onClose())
                .bounds(x+100,y+112,100,20).build());
    }

    private void write(boolean json){
        try {
            var file=json?work.share(out):DimensionProjectStore.export(home.target(),out,work.list(),work.index());
            minecraft.gui.setScreen(ProjectMessageScreen.exported(home,file,tr(json?"shared":"packed"),
                    json?tr("share_hint"):tr("dependencies").copy().append("\n").append(Component.translatable("customdimensions.work.install"))));
        } catch(IOException | RuntimeException error){failure("failed",error);}
    }

    private void imports(){
        int w=Math.min(440,width-20);
        addRenderableOnly((g,mx,my,dt)->g.centeredText(font,title,width/2,10,0xFFFFDD88));
        var form=addRenderableWidget(new EditorFormList(minecraft,(width-w)/2,28,w,height-66));
        form.note(tr("drop"));
        if(work.index().isPresent())form.action(null,tr("detach",work.index().get().entries().size()),
                ()->{work.index(null);rebuildWidgets();},null);
        for(String location:List.of("imports/customdimensions","exports/customdimensions","custombiomes/exports","exports/custombiomes")){
            var dir=minecraft.gameDirectory.toPath().resolve(location);
            if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))continue;
            try(var paths=Files.list(dir)){
                var files=paths.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
                        .filter(p->location.contains("custombiomes")?extension(p,".zip"):
                                extension(p,".json") || location.startsWith("imports") && extension(p,".zip"))
                        .sorted().limit(101).toList();
                if(files.isEmpty())continue;
                form.note(Component.literal(location).withColor(0xFFDD88));
                for(Path file:files.stream().limit(100).toList())
                    form.action(null,Component.literal(file.getFileName().toString()),()->read(file),null)
                            .setTooltip(Tooltip.create(Component.literal(file.getFileName().toString())));
                if(files.size()>100)form.note(tr("more"));
            } catch(IOException | RuntimeException error){form.note(tr("bad"));}
        }
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose())
                .bounds(width/2-55,height-28,110,20).build());
    }

    private static boolean extension(Path path,String suffix){
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(suffix);
    }

    @Override public void onFilesDrop(List<Path> files){
        if(!adding)return;
        if(files.size()==1)read(files.getFirst());
        else failure("bad",null);
    }

    private void read(Path file){
        try {
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Not a regular file");
            if(extension(file,".zip")){
                if(Files.size(file)>32*1024*1024)throw new IOException("Oversized ZIP");
                var names=BiomeExportIndex.read(file).orElseThrow(()->new IOException("No Biomes V1 index"));
                confirm(tr("biomes",names.entries().size()),()->{work.index(names);onClose();});
                return;
            }
            if(!extension(file,".json"))throw new IOException("Not a project share");
            var addition=work.preview(file);
            var all=addition.next().list();
            var target=home.target();
            var registry=DimensionCatalog.forWorld(target.isGlobal()?null:Path.of(target.savePath()));
            var report=DimensionValidation.inspect(registry,work.index(),all);
            report.requireValid();
            int count=all.size()-work.list().size();
            var body=count==1?tr("one",target.displayName()):tr("add",count,target.displayName());
            if(!report.missing().isEmpty())body=body.copy().append("\n").append(DimensionPreview.tr("missing").withColor(0xFFDD88));
            confirm(body,()->{
                try {work.merge(addition);minecraft.gui.setScreen(new DimensionLibraryScreen(home));}
                catch(IOException error){failure("bad",error);}
            });
        } catch(IOException | RuntimeException error){
            failure(error.getMessage()!=null && error.getMessage().startsWith("Duplicate ")?"conflict":"bad",error);
        }
    }

    private void confirm(Component body,Runnable accept){
        minecraft.gui.setScreen(new ProjectMessageScreen(title,body,()->minecraft.gui.setScreen(this),accept,
                tr("confirm"),Component.translatable("gui.cancel")).over(this));
    }

    private void failure(String key,Exception error){
        if(error!=null)CustomDimensionsMod.LOGGER.warn("Local transfer refused: {}",error.getClass().getSimpleName());
        minecraft.gui.setScreen(new ProjectMessageScreen(title,key.equals("conflict")?tr(key,error.getMessage().substring(error.getMessage().lastIndexOf(' ')+1)):tr(key),()->minecraft.gui.setScreen(this),null).over(this));
    }

    @Override public void onClose(){minecraft.gui.setScreen(home);}
}
