package dev.gga.techextensions.init;

import dev.gga.techextensions.TechExtensions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

public class TEBlockSettings {
    private static BlockBehaviour.Properties metal(String name) {
        return BlockBehaviour.Properties.of()
                .sound(BlockSoundSets.METAL)
                .mapColor(MapColor.METAL)
                .strength(2f, 2f)
                .setId(key(name));
    }

    public static BlockBehaviour.Properties fan(String name) {
        return metal(name).strength(1f, 1f);
    }

    private static ResourceKey<Block> key(String name) {
        return ResourceKey.create(
                BuiltInRegistries.BLOCK.key(), Identifier.fromNamespaceAndPath(TechExtensions.MOD_ID, name));
    }

    private TEBlockSettings() {}
}
