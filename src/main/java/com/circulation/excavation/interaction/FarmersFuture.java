package com.circulation.excavation.interaction;

import com.circulation.excavation.SupernovaExcavation;
import net.minecraft.block.state.IBlockState;
import org.jetbrains.annotations.Nullable;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.FFDGameplayEvents;
import xy177.farmersfuturedelight.common.registry.FFDBlocks;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

final class FarmersFuture {
    private static final MethodHandle STRIP = resolve("strippedVariant", IBlockState.class);
    private static final MethodHandle PATH = resolve("isDirtPathConvertible", boolean.class);

    private FarmersFuture() {
    }

    @Nullable
    private static MethodHandle resolve(String name, Class<?> result) {
        try {
            Method method = FFDGameplayEvents.class.getDeclaredMethod(name, IBlockState.class);
            method.setAccessible(true);
            MethodHandle handle = MethodHandles.lookup().unreflect(method);
            if (!handle.type().equals(MethodType.methodType(result, IBlockState.class)))
                throw new NoSuchMethodException(method.toString());
            return handle;
        } catch (ReflectiveOperationException | SecurityException e) {
            SupernovaExcavation.LOGGER.warn("Unsupported Farmer's Future Delight function {}", name, e);
            return null;
        }
    }

    static boolean supports(Interactions action, IBlockState state) {
        try {
            return switch (action) {
                case STRIP -> STRIP != null && (IBlockState) STRIP.invokeExact(state) != null;
                case PATH -> FFDConfig.shovelCreatesDirtPath && PATH != null && (boolean) PATH.invokeExact(state);
                case TILL -> state.getBlock() == FFDBlocks.ROOTED_DIRT;
                default -> false;
            };
        } catch (Error e) {
            throw e;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
