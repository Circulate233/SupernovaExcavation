package com.circulation.excavation.proxy;

import com.circulation.excavation.Reference;
import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.entity.BulkDrop;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.selection.Traversal;
import com.circulation.excavation.server.Drops;
import com.circulation.excavation.server.ServerEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.registry.EntityRegistry;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        Settings.migrateMatching();
        Settings.applyLimits();
        Messages.register();
        EntityRegistry.registerModEntity(new ResourceLocation(Reference.MOD_ID, "bulk_drop"), BulkDrop.class,
            "bulk_drop", 0, SupernovaExcavation.instance, 64, 5, true);
        MinecraftForge.EVENT_BUS.register(ServerEvents.INSTANCE);
        MinecraftForge.EVENT_BUS.register(Drops.class);
        MinecraftForge.EVENT_BUS.register(Settings.class);
    }

    public void postInit() {
        Traversal.initialize();
        Interactions.register();
    }

    public void serverAboutToStart() {
        ServerEvents.INSTANCE.start();
    }

    public void serverStopped() {
        ServerEvents.INSTANCE.shutdown();
    }

    public void reload() {
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server != null) server.addScheduledTask(() -> ServerEvents.INSTANCE.reload(server));
    }

    public void receive(Settings.Server config) {
    }
}
