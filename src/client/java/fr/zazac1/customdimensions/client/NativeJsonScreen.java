package fr.zazac1.customdimensions.client;

import com.google.gson.*;
import java.util.function.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Native multiline editor. Invalid input stays here; Apply copies only validated JSON. */
final class NativeJsonScreen extends WorkbenchScreen {
    private final Screen parent;private final Predicate<JsonObject> validate;private final Consumer<JsonObject> apply;
    private String text,initial;private boolean valid;
    NativeJsonScreen(Screen parent,String title,JsonObject value,Predicate<JsonObject> validate,Consumer<JsonObject> apply){
        super(Component.translatable(title));this.parent=parent;this.validate=validate;this.apply=apply;
        text=initial=new GsonBuilder().setPrettyPrinting().create().toJson(value);
    }
    @Override protected void init(){
        addRenderableOnly((g,x,y,d)->{
            g.centeredText(font,font.plainSubstrByWidth(title.getString(),width-24),width/2,10,ScreenStyle.TEXT);
            ScreenStyle.status(g,font,Component.translatable(valid?"customdimensions.json.codec_hint":"customdimensions.json.invalid"),width,height-62,3,valid?ScreenStyle.MUTED:0xFFFF7777);
        });
        var field=MultiLineEditBox.builder().setX(12).setY(30).setShowBackground(true).build(font,width-24,height-114,Component.translatable("customdimensions.json.input"));
        field.setCharacterLimit(Math.max(2*1024*1024,text.length()+65536));field.setValue(text);addRenderableWidget(field);
        var done=addRenderableWidget(Button.builder(Component.translatable("customdimensions.json.apply"),b->{apply.accept(parsed.deepCopy());minecraft.gui.setScreen(parent);}).bounds(width/2+4,height-28,110,20).build());
        field.setValueListener(value->{text=value;done.active=valid=valid(value);});done.active=valid=valid(text);
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.back"),b->onClose()).bounds(width/2-114,height-28,110,20).build());
    }
    private JsonObject parsed;
    private boolean valid(String value){
        try {
            parsed=fr.zazac1.customdimensions.StrictJson.object(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return validate.test(parsed);
        } catch(java.io.IOException | RuntimeException error){return false;}
    }
    @Override public void onClose(){minecraft.gui.setScreen(text.equals(initial)?parent:new DraftDiscardScreen(this,parent));}
}
