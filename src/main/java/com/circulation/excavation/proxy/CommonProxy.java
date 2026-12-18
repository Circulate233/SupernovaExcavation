package com.circulation.excavation.proxy;

import com.circulation.excavation.entity.BulkDrop;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.server.Drops;
import com.circulation.excavation.server.ServerEvents;
import com.circulation.excavation.Settings;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.ModLoadingContext;

public class CommonProxy {
    public void initialize() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, Settings.SERVER_SPEC);
        Messages.register();
        var bus = FMLJavaModLoadingContext.get().getModEventBus();
        BulkDrop.TYPES.register(bus);
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(Interactions::register));
        MinecraftForge.EVENT_BUS.register(Drops.class);
        ServerEvents server = ServerEvents.INSTANCE;
        MinecraftForge.EVENT_BUS.register(server);
        FMLJavaModLoadingContext.get().getModEventBus().addListener((ModConfigEvent event) -> {
            if (event.getConfig().getSpec() == Settings.SERVER_SPEC) server.invalidate();
        });
    }
}
