package dev.gga.techextensions;

import dev.gga.techextensions.client.TEClientGuiType;
import dev.gga.techextensions.client.TETooltipHandler;
import dev.gga.techextensions.client.entity.BubbleTrapEntityRenderer;
import dev.gga.techextensions.client.entity.BubbleTrapModel;
import dev.gga.techextensions.client.gui.GuiBubbleGun;
import dev.gga.techextensions.client.gui.GuiResonanceScanner;
import dev.gga.techextensions.client.gui.GuiVacuumGun;
import dev.gga.techextensions.client.particle.ShrinkRayParticle;
import dev.gga.techextensions.client.tint.ResonanceScannerScreenTintSource;
import dev.gga.techextensions.init.TEContent;
import dev.gga.techextensions.particle.TEParticleTypes;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

public class TechExtensionsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        TETooltipHandler.setup();
        registerScreen(TEContent.BUBBLE_GUN_MENU, GuiBubbleGun::new);
        registerScreen(TEContent.RESONANCE_SCANNER_MENU, GuiResonanceScanner::new);
        registerScreen(TEContent.VACUUM_GUN_MENU, GuiVacuumGun::new);
        Registry.register(
                BuiltInClientRegistries.ITEM_TINT_SOURCE_TYPE,
                Identifier.fromNamespaceAndPath(TechExtensions.MOD_ID, "resonance_scanner_screen_color"),
                ResonanceScannerScreenTintSource.MAP_CODEC);
        // Render type for Electric Ducted Fan is set via block model JSON (render_type: cutout)
        registerMachineGuis();
        registerParticles();
        registerEntityRenderers();
    }

    /** Screens are looked up by the id of their menu type. */
    private static <M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> void registerScreen(
            MenuType<M> menu, MenuScreens.ScreenConstructor<M, S> factory) {
        Registry.register(BuiltInClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU.getKey(menu), factory);
    }

    @SuppressWarnings("unused")
    private void registerMachineGuis() {
        // Forces TEClientGuiType static initialization which registers the screens
        var _unused = TEClientGuiType.ELECTRIC_DUCTED_FAN;
    }

    private void registerParticles() {
        ParticleProviderRegistry.getInstance().register(TEParticleTypes.SHRINK_RAY, ShrinkRayParticle.Provider::new);
    }

    private void registerEntityRenderers() {
        ModelLayerRegistry.registerModelLayer(BubbleTrapModel.LAYER_LOCATION, BubbleTrapModel::createBodyLayer);
        EntityRenderers.register(
                BuiltInClientRegistries.ENTITY_RENDERER, TEContent.BUBBLE_TRAP_ENTITY, BubbleTrapEntityRenderer::new);
    }
}
