package com.circulation.excavation.proxy;

import com.circulation.excavation.client.ConfigScreen;
import com.circulation.excavation.client.Controls;
import com.circulation.excavation.entity.BulkDrop;
import com.circulation.excavation.Settings;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.ModLoadingContext;

public final class ClientProxy extends CommonProxy {
    @Override
    public void initialize() {
        super.initialize();
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, Settings.CLIENT_SPEC);
        FMLJavaModLoadingContext.get().getModEventBus().addListener((EntityRenderersEvent.RegisterRenderers event) ->
            event.registerEntityRenderer(BulkDrop.TYPE.get(), ItemEntityRenderer::new));
        Controls controls = new Controls();
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
            () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) ->
                new ConfigScreen(parent, controls)));
        FMLJavaModLoadingContext.get().getModEventBus().addListener(controls::register);
        FMLJavaModLoadingContext.get().getModEventBus().addListener((ModConfigEvent.Reloading event) -> {
            if (event.getConfig().getSpec() == Settings.CLIENT_SPEC || event.getConfig().getSpec() == Settings.SERVER_SPEC) controls.reload();
        });
        MinecraftForge.EVENT_BUS.register(controls);
    }
}
