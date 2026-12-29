package fr.zazac1.customdimensions.mixin.client;

import fr.zazac1.customdimensions.client.ClientInit;
import fr.zazac1.customdimensions.client.EditorMenuButton;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
    protected PauseScreenMixin(Component title) { super(title); }

    @Inject(method = "createPauseMenu", at = @At("TAIL"))
    private void customdimensions$addHomeButton(CallbackInfo ci) {
        if (minecraft.getSingleplayerServer() == null) return;
        int x = width - 28;
        int y = EditorMenuButton.y(height, false);
        addRenderableWidget(EditorMenuButton.create(x, y,
                () -> minecraft.gui.setScreen(fr.zazac1.customdimensions.client.HomeScreen.fromPauseMenu(this))));
        addRenderableOnly((graphics, mouseX, mouseY, delta) -> {
            graphics.nextStratum();
            graphics.blit(EditorMenuButton.ICON, x + 2, y + 2, x + 18, y + 18, 0F, 1F, 0F, 1F);
        });
    }
}
