package com.circulation.excavation.api;

import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;
import java.util.Objects;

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
