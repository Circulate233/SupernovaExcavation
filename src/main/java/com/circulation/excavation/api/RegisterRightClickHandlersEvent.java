package com.circulation.excavation.api;

import net.minecraftforge.fml.common.eventhandler.Event;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Consumer;

public final class RegisterRightClickHandlersEvent extends Event {
    private final Consumer<IRightClickHandler> registry;

    public RegisterRightClickHandlersEvent(@NotNull Consumer<IRightClickHandler> registry) {
        this.registry = registry;
    }

    @SuppressWarnings("unused")
    public void register(@NotNull IRightClickHandler handler) {
        registry.accept(Objects.requireNonNull(handler));
    }
}
