package io.github.nolanbetter.burrow.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenAccess {
    @Accessor("hoveredSlot")
    Slot burrow$hoveredSlot();

    @Invoker("slotClicked")
    void burrow$slotClicked(Slot slot, int id, int button, ContainerInput kind);
}
