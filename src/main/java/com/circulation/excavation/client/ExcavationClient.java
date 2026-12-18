package com.circulation.excavation.client;

import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.entity.BulkDrop;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = SupernovaExcavation.ID, dist = Dist.CLIENT)
public final class ExcavationClient {
    public ExcavationClient(IEventBus bus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, Settings.CLIENT_SPEC);
        Controls controls = new Controls();
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new ConfigScreen(parent, controls));
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
            event.registerEntityRenderer(BulkDrop.TYPE.get(), ItemEntityRenderer::new));
        bus.addListener(controls::register);
        bus.addListener(Outline::register);
        bus.addListener((ModConfigEvent.Loading event) -> controls.reload());
        bus.addListener((ModConfigEvent.Reloading event) -> controls.reload());
        NeoForge.EVENT_BUS.register(controls);
    }
}
