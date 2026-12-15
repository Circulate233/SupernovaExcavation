package com.circulation.excavation.proxy;

import com.circulation.excavation.Settings;
import com.circulation.excavation.client.Controls;
import com.circulation.excavation.entity.BulkDrop;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderEntityItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

@SuppressWarnings("unused")
public class ClientProxy extends CommonProxy {
    private Controls controls;

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        super.preInit(event);
        controls = new Controls();
        MinecraftForge.EVENT_BUS.register(controls);
        RenderingRegistry.registerEntityRenderingHandler(BulkDrop.class,
            manager -> new RenderEntityItem(manager, Minecraft.getMinecraft().getRenderItem()));
    }

    @Override
    public void reload() {
        super.reload();
        controls.reload();
    }

    @Override
    public void receive(Settings.Server config) {
        controls.receive(config);
    }
}
