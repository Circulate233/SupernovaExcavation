package com.circulation.excavation;

import com.circulation.excavation.entity.BulkDrop;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.server.Drops;
import com.circulation.excavation.server.ServerEvents;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(SupernovaExcavation.ID)
public final class SupernovaExcavation {
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final String ID = "nove_excavation";

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(ID, path);
    }

    public SupernovaExcavation(IEventBus bus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, Settings.SERVER_SPEC);
        BulkDrop.TYPES.register(bus);
        bus.addListener(Messages::register);
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(Interactions::register));
        bus.addListener((ModConfigEvent.Reloading event) -> {
            if (event.getConfig().getSpec() == Settings.SERVER_SPEC) ServerEvents.INSTANCE.invalidate();
        });
        NeoForge.EVENT_BUS.register(Drops.class);
        NeoForge.EVENT_BUS.register(ServerEvents.INSTANCE);
    }
}
