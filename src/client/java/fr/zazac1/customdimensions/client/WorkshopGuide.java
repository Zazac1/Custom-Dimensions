package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.*;
import fr.zazac1.customdimensions.client.tutorial.TutorialSession;
import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static fr.zazac1.customdimensions.client.DimensionHelpScreen.tr;

/** Only navigation receives input. Detached scenes never tick or perform a file operation. */
final class WorkshopGuide extends WorkbenchScreen {
    static final List<String> STEPS=List.of("target","create","general","biomes","verify","stage","save","files");
    private final TutorialSession<String> session=new TutorialSession<>("dimensions",1,
            STEPS.stream().map(id->new TutorialSession.Step<String>(id,id,id::equals)).toList());
    private final Screen parent;
    private boolean failed;
    private Screen scene;

    WorkshopGuide(Screen parent,boolean resume){
        super(tr("welcome"));
        this.parent=parent;
        if(resume && GuideSettings.resume())seek(GuideSettings.next);
        checkpoint();
    }

    private void seek(String id){session.restore(new TutorialSession.Progress("dimensions",1,id));}
    private void checkpoint(){failed=!GuideSettings.save(session.checkpoint().nextStep(),GuideSettings.tabs);}
    int step(){return session.view().completed();}
    private Component detail(){return tr("step."+STEPS.get(step()));}
    @Override public Component getNarrationMessage(){
        return session.view().done()?tr("done"):tr("count",step()+1,STEPS.size()).copy().append(". ").append(detail());
    }

    private Button focusButton(){
        var home=new HomeScreen(this,EditorTarget.GLOBAL,false);
        if(step()>=2 && step()<=5){
            var project=new DimensionProject();
            project.name=tr("sample").getString();
            project.id="demo:forest";
            project.useTemplate("minecraft:overworld",DimensionCatalog.vanilla().getAsJsonObject("dimensions")
                    .get("minecraft:overworld").toString(),java.util.Map.of());
            if(step()>=3)project.source(GenerationSettings.fixed("minecraft:forest"));
            var editor=new DimensionEditorScreen(home,this,project);
            editor.demoTab(step()==3?"biomes":step()==4?"source":"general");
            scene=editor;
        }else scene=home;
        scene.init(width,height);
        var buttons=scene.children().stream().filter(Button.class::isInstance).map(Button.class::cast).toList();
        if(scene==home){
            int index=switch(step()){case 0->0;case 1->3;case 6->5;default->6;};
            var focus=buttons.get(index);
            if(step()==6)focus.active=true;
            return focus;
        }
        String id=switch(step()){case 2->"tab.general";case 3->"tab.biomes";case 4->"tab.source";default->"save";};
        String text=Component.translatable("customdimensions.editor."+id).getString();
        return buttons.stream().filter(b->b.getMessage().getString().equals(text)).findFirst().orElseThrow();
    }

    private void compact(){
        var label=Component.translatable("customdimensions."+switch(step()){
            case 0->"home.select_world";case 1->"home.create";case 2->"editor.tab.general";
            case 3->"editor.tab.biomes";case 4->"editor.tab.source";case 5->"editor.save";
            case 6->"home.save";default->"button.export";
        });
        int w=Math.min(250,width-30);
        boolean globe=step()==0;
        var button=Button.builder(globe?Component.empty():label,b->{}).bounds((width-w)/2,20,w,28).build();
        addRenderableOnly((g,mx,my,dt)->{
            button.extractRenderState(g,-100,-100,dt);
            if(globe){
                g.nextStratum();
                CustomDimensionsSprites.draw(g,CustomDimensionsSprites.GLOBE,button.getX()+11,26,16);
                g.centeredText(font,label,width/2,24,ScreenStyle.TEXT);
                g.centeredText(font,Component.translatable("customdimensions.home.global"),width/2,35,0xFFB8B8B8);
            }
        });
        highlight(button);
    }

    @Override protected void init(){
        scene=null;
        if(session.view().done()){
            addRenderableOnly((g,x,y,d)->ScreenStyle.status(g,font,failed?tr("failed"):tr("done"),width,height/2-36,3,0xFFFFDD88));
            addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose())
                    .bounds(width/2-100,height/2+8,200,20).build());
            return;
        }
        if(width<610 || height<310){compact();return;}
        var focus=focusButton();
        addRenderableOnly((g,mx,my,dt)->scene.extractRenderState(g,-100,-100,dt));
        highlight(focus);
    }

    private void highlight(Button focus){
        var view=session.view();
        int w=Math.min(344,width-16);
        var lines=font.split(detail(),w-20);
        int h=56+lines.size()*11;
        boolean fields=scene instanceof DimensionEditorScreen && step()>=2 && step()<=4;
        int left=fields?10:focus.getX()-2,right=fields?width-10:focus.getRight()+2,top=focus.getY()-2;
        int bottom=fields?Math.min(height-56,height-h-14):focus.getBottom()+2;
        int x=Math.clamp((left+right-w)/2,8,width-w-8);
        int y=bottom+8+h<=height-2?bottom+8:Math.max(2,top-h-8);
        int arrow=Math.clamp((left+right)/2,x+6,x+w-6);
        addRenderableOnly((g,mx,my,dt)->{
            g.nextStratum();
            int shade=0xC0101216,gold=0xFFFFDD88;
            g.fill(0,0,width,top,shade);g.fill(0,top,left,bottom,shade);
            g.fill(right,top,width,bottom,shade);g.fill(0,bottom,width,height,shade);
            g.outline(left,top,right-left,bottom-top,gold);
            if(fields)g.outline(focus.getX()-2,top,focus.getWidth()+4,focus.getHeight()+4,gold);
            int start=y>=bottom?bottom:y+h;
            g.fill(arrow,start,arrow+2,start+8,gold);
            g.fill(x,y,x+w,y+h,0xFF171B20);g.outline(x,y,w,h,0xFF919BAF);
            g.centeredText(font,tr("count",step()+1,STEPS.size()),x+w/2,y+8,gold);
            int row=y+22;
            for(var line:lines){g.text(font,line,x+10,row,ScreenStyle.TEXT);row+=11;}
            if(failed)g.centeredText(font,tr("failed"),width/2,height-12,0xFFFF7777);
        });
        int bw=(w-24)/3,by=y+h-27;
        addRenderableWidget(Button.builder(tr("prev"),b->{
            seek(STEPS.get(step()-1));checkpoint();rebuildWidgets();
        }).bounds(x+8,by,bw,20).build()).active=step()>0;
        addRenderableWidget(Button.builder(tr(step()==STEPS.size()-1?"finish":"next"),b->{
            session.submit(view,view.current().orElseThrow().id());checkpoint();rebuildWidgets();
        }).bounds(x+12+bw,by,bw,20).build());
        addRenderableWidget(Button.builder(tr("quit"),b->onClose()).bounds(x+16+2*bw,by,bw,20).build());
    }

    @Override public void onClose(){minecraft.gui.setScreen(parent);}
}
