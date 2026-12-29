package fr.zazac1.customdimensions.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Same title-screen component fallback as Custom Recipe, for the vanilla icons. */
final class ClientItemIcons {
    static ItemStack stack(Identifier id) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            var stack = connection.registryAccess().lookup(Registries.ITEM).flatMap(registry -> registry.get(id))
                    .map(ItemStack::new).orElse(ItemStack.EMPTY);
            if (!stack.isEmpty()) return stack;
        }
        return BuiltInRegistries.ITEM.get(id).map(holder -> {
            if (!holder.areComponentsBound()) holder.bindComponents(DataComponentMap.builder()
                    .set(DataComponents.ITEM_MODEL, id)
                    .set(DataComponents.ITEM_NAME, Component.translatable(holder.value().getDescriptionId()))
                    .set(DataComponents.MAX_STACK_SIZE, 64).build());
            return new ItemStack(holder);
        }).orElse(ItemStack.EMPTY);
    }

    private ClientItemIcons() {}
}
