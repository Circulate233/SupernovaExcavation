package com.circulation.excavation;

import com.circulation.excavation.proxy.ClientProxy;
import com.circulation.excavation.proxy.CommonProxy;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.DistExecutor;
import org.slf4j.Logger;

@Mod(SupernovaExcavation.ID)
public final class SupernovaExcavation {
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final String ID = "nove_excavation";

    public SupernovaExcavation() {
        CommonProxy proxy = DistExecutor.unsafeRunForDist(() -> ClientProxy::new, () -> CommonProxy::new);
        proxy.initialize();
    }
}
