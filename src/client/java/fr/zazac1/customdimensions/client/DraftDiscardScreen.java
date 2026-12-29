package fr.zazac1.customdimensions.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Escape always keeps the editor, including malformed inputs. */
final class DraftDiscardScreen extends ProjectMessageScreen {
    DraftDiscardScreen(Screen editor, Screen returnScreen) {
        super(Component.translatable("customdimensions.editor.discard.title"),
                Component.translatable("customdimensions.editor.discard.body"),
                () -> Minecraft.getInstance().gui.setScreen(editor),
                () -> Minecraft.getInstance().gui.setScreen(returnScreen),
                Component.translatable("customdimensions.editor.discard.confirm"),
                Component.translatable("customdimensions.editor.discard.keep"));
    }
}
