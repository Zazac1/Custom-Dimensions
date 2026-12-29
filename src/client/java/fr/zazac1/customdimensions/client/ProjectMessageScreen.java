package fr.zazac1.customdimensions.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Readable local operation result or confirmation. Escape never confirms. */
class ProjectMessageScreen extends Screen {
    private final Component body;
    private final Runnable back, confirm;
    private final Component accept, cancel;
    private Screen backdrop;

    ProjectMessageScreen over(Screen parent) {
        backdrop=parent;
        return this;
    }

    ProjectMessageScreen(Component heading, Component body, Runnable back, Runnable confirm) {
        this(heading,body,back,confirm,Component.translatable("gui.yes"),Component.translatable(confirm==null?"gui.ok":"gui.cancel"));
    }

    ProjectMessageScreen(Component heading, Component body, Runnable back, Runnable confirm, Component accept, Component cancel) {
        super(heading);
        this.accept=accept;
        this.cancel=cancel;
        this.body = body;
        this.back = back;
        this.confirm = confirm;
    }

    static ProjectMessageScreen exported(Screen parent, java.nio.file.Path path, Component title, Component warning) {
        var client=net.minecraft.client.Minecraft.getInstance();
        String full=path.toAbsolutePath().normalize().toString();
        String shown=full.length()>86?"…/"+path.getParent().getFileName()+"/"+path.getFileName():full;
        return new ProjectMessageScreen(title,warning.copy().append("\n\n")
                .append(Component.literal(shown).withColor(0xBBDDEE)),()->client.gui.setScreen(parent),
                ()->client.keyboardHandler.setClipboard(full),DimensionPreview.tr("copy"),Component.translatable("gui.ok"));
    }

    @Override public Component getNarrationMessage() { return title.copy().append(". ").append(body); }

    @Override protected void init() {
        if(backdrop!=null && (backdrop.width!=width || backdrop.height!=height))backdrop.resize(width,height);
        int w = Math.min(backdrop!=null?364:370,width-24), x = (width-w)/2;
        var lines = font.split(body,w-24);
        int h = Math.min(height-16, Math.max(backdrop!=null?144:0,(backdrop!=null?82:74)+lines.size()*11)), y = (height-h)/2;
        addRenderableOnly((g,mx,my,dt) -> {
            if(backdrop!=null){
                backdrop.extractRenderState(g,-100,-100,dt);
                g.nextStratum();
            }
            g.fill(0,0,width,height,0x99000000);
            g.fill(x,y,x+w,y+h,0xFF171B20);
            g.outline(x,y,w,h,0xFF7F8B92);
            g.centeredText(font,title,width/2,y+10,0xFFFFDD88);
            int bar=backdrop==null?y+24:y+h-44;
            g.fill(x+8,bar,x+w-8,bar+1,0xFF505A60);
            int textY=y+32;
            for (var line:lines) {
                if(textY+10>y+h-(backdrop==null?34:46)) break;
                g.centeredText(font,line,width/2,textY,0xFFFFFFFF);
                textY+=11;
            }
        });
        if (confirm!=null) {
            addRenderableWidget(Button.builder(accept,b -> confirm.run())
                    .bounds(width/2-132,y+h-30,128,20).build());
        }
        addRenderableWidget(Button.builder(cancel,b -> onClose())
                .bounds(width/2+(confirm==null?-64:4),y+h-30,128,20).build());
    }

    @Override public void onClose() { back.run(); }
}
