package fr.zazac1.customdimensions.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Help never takes ownership of the caller or its unsaved draft. */
final class DimensionHelpScreen extends WorkbenchScreen {
    private static final String[] TOPICS={"target","create","biomes","verify","stage","save","files","errors"};
    private static final String[] ICONS={"map","crafting_table","oak_sapling","spyglass","book","bookshelf","chest","redstone_torch"};
    private final Screen parent;
    private final boolean invite,direct;
    private int topic=-1;

    DimensionHelpScreen(Screen parent,boolean invite){
        super(Component.translatable("customdimensions.home.help"));
        this.parent=parent;
        this.invite=invite;
        direct=parent instanceof DimensionEditorScreen;
        if(direct)topic=1;
        GuideSettings.load();
    }

    static Component tr(String key,Object... values){return Component.translatable("customdimensions.guide."+key,values);}
    static Component resumeLabel(){
        return tr("resume_step",WorkshopGuide.STEPS.indexOf(GuideSettings.next)+1,WorkshopGuide.STEPS.size());
    }
    private void button(String key,int x,int y,int w,Runnable action){
        addRenderableWidget(Button.builder(key.equals("resume")?resumeLabel():tr(key),b->action.run()).bounds(x,y,w,20).build());
    }
    private void start(boolean resume){minecraft.gui.setScreen(new WorkshopGuide(invite?parent:this,resume));}

    @Override public Component getNarrationMessage(){
        return topic>=0?tr(TOPICS[topic]).copy().append(". ").append(tr("body."+TOPICS[topic]))
                :invite?tr("invite"):title;
    }

    @Override protected void init(){
        int w=Math.min(invite?290:412,width-(invite?32:16)),x=(width-w)/2;
        boolean resume=GuideSettings.resume();
        if(invite){
            var lines=font.split(tr("invite"),w-8);
            int y=(height-90-lines.size()*12)/2;
            int by=y+34+lines.size()*12;
            addRenderableOnly((g,mx,my,dt)->{
                g.fill(x-9,y-10,x+w+9,by+52,0xFF171B20);
                g.outline(x-9,y-10,w+18,by+62-y,0xFF81899A);
                CustomDimensionsSprites.draw(g,CustomDimensionsSprites.GLOBE,x+2,y,16);
                g.centeredText(font,tr("welcome"),width/2+8,y+4,0xFFFFDD88);
                int row=y+24;
                for(var line:lines){g.centeredText(font,line,width/2,row,ScreenStyle.TEXT);row+=12;}
            });
            button(resume?"resume":"start",x,by,w,()->start(resume));
            button("later",x,by+25,w/2-2,this::onClose);
            button("skip",x+w/2+2,by+25,w/2-2,()->{
                if(GuideSettings.save("",GuideSettings.tabs))onClose();
                else minecraft.gui.setScreen(new ProjectMessageScreen(title,tr("failed"),this::onClose,null));
            });
            return;
        }
        addRenderableOnly((g,mx,my,dt)->g.centeredText(font,topic<0?title:tr(TOPICS[topic]),width/2,9,0xFFFFDD88));
        if(topic>=0){
            button("example_button",x,height-50,w,()->start(false));
            var form=addRenderableWidget(new EditorFormList(minecraft,x,28,w,height-82));
            form.noteColor(ScreenStyle.TEXT);
            form.note(tr("body."+TOPICS[topic]));
            form.note(tr("example."+TOPICS[topic]));
        }else{
            button("replay",x,26,resume?w/2-2:w,()->start(false));
            if(resume)button("resume",x+w/2+2,26,w/2-2,()->start(true));
            for(int i=0;i<TOPICS.length;i++){
                int index=i,left=x+(i%2)*(w/2+2),y=55+i/2*24;
                addRenderableOnly((g,mx,my,dt)->CustomDimensionsSprites.draw(g,Identifier.withDefaultNamespace(ICONS[index]),left,y+2,16));
                button(TOPICS[i],left+20,y,w/2-23,()->{topic=index;rebuildWidgets();});
            }
        }
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose())
                .bounds(x,height-26,w/2-2,20).build());
        button("discord",x+w/2+2,height-26,w/2-2,()->ConfirmLinkScreen.confirmLinkNow(this,
                java.net.URI.create("https://discord.gg/fw6J3wuNUC"),false));
    }

    @Override public void onClose(){
        if(topic>=0&&!direct){topic=-1;rebuildWidgets();}
        else minecraft.gui.setScreen(parent);
    }
}
