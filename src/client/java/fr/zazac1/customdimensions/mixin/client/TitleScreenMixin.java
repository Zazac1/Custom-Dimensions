package fr.zazac1.customdimensions.mixin.client;

import fr.zazac1.customdimensions.client.ClientInit;
import fr.zazac1.customdimensions.client.EditorMenuButton;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {
    protected TitleScreenMixin(Component title) { super(title); }

    @Inject(method = "init", at = @At("TAIL"))
    private void customdimensions$addHomeButton(CallbackInfo ci) {
        if (FabricLoader.getInstance().isModLoaded("modmenu")) return;
        int x = width - 28;
        int y = EditorMenuButton.y(height, true);
        addRenderableWidget(EditorMenuButton.create(x, y, () -> ClientInit.openHome(this)));
        addRenderableOnly((graphics, mouseX, mouseY, delta) -> {
            graphics.nextStratum();
            graphics.blit(EditorMenuButton.ICON, x + 2, y + 2, x + 18, y + 18, 0F, 1F, 0F, 1F);
        });
    }
}
