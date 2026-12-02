package dev.hollowing.item;

import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/**
 * A lantern that does not light anything, and yet nothing comes near you while you
 * carry it. Dread still climbs, but never past the soft cap, so it is a buffer and
 * not a cure.
 */
public class HollowLanternItem extends Item {
    public HollowLanternItem(Settings settings) {
        super(settings);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.thehollowing.hollow_lantern.tooltip").formatted(Formatting.GRAY));
    }
}
