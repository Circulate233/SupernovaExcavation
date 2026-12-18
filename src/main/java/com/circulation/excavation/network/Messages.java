package com.circulation.excavation.network;

import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.server.ServerEvents;
import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.config.ConfigTracker;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.io.IOException;
import java.nio.file.Files;

public final class Messages {
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        new ResourceLocation(SupernovaExcavation.ID, "controls"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private static final String CONFIG = SupernovaExcavation.ID + "-server.toml";

    private Messages() {}

    public static void sync(MinecraftServer server) {
        if (server.getPlayerCount() == 0) return;
        try {
            var config = ConfigTracker.INSTANCE.fileMap().get(CONFIG);
            if (config == null) return;
            var packet = new RulesUpdate(Files.readAllBytes(config.getFullPath()));
            for (var player : server.getPlayerList().getPlayers()) {
                if (!player.connection.connection.isMemoryConnection())
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
            }
        } catch (IOException error) {
            SupernovaExcavation.LOGGER.error("Unable to sync server configuration", error);
        }
    }

    private record RulesUpdate(byte[] data) {}

    public static void register() {
        CHANNEL.messageBuilder(Input.class, 0, NetworkDirection.PLAY_TO_SERVER)
            .encoder(Input::write).decoder(Input::read).consumerMainThread((input, context) -> {
                var player = context.get().getSender();
                if (player != null) ServerEvents.INSTANCE.input(player, input.held && !input.right, input.held && input.right, input.shape, input.mode, input.tiles, input.reload);
            }).add();
        CHANNEL.messageBuilder(Undo.class, 1, NetworkDirection.PLAY_TO_SERVER)
            .encoder((request, buffer) -> {}).decoder(buffer -> new Undo()).consumerMainThread((request, context) -> {
                var player = context.get().getSender();
                if (player != null) ServerEvents.INSTANCE.undo(player);
            }).add();
        CHANNEL.messageBuilder(Exclusions.class, 2, NetworkDirection.PLAY_TO_SERVER)
            .encoder(Exclusions::write).decoder(Exclusions::read).consumerMainThread((request, context) -> {
                var player = context.get().getSender();
                if (player != null) ServerEvents.INSTANCE.preferences(player, request.blocks, request.tags);
            }).add();
        CHANNEL.messageBuilder(RulesUpdate.class, 3, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((update, buffer) -> buffer.writeByteArray(update.data))
            .decoder(buffer -> new RulesUpdate(buffer.readByteArray(1048576)))
            .consumerMainThread((update, context) -> ConfigTracker.INSTANCE.fileMap().get(CONFIG).acceptSyncedConfig(update.data)).add();
    }

    public static void send(Object input) {
        CHANNEL.sendToServer(input);
    }

    public record Undo() {}

    public record Exclusions(String[] blocks, String[] tags) {
        private void write(FriendlyByteBuf buffer) {
            for (String[] rules : new String[][]{blocks, tags}) {
                buffer.writeVarInt(rules.length);
                for (String rule : rules) buffer.writeUtf(rule, 512);
            }
        }

        private static String[] rules(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            if (size < 0 || size > 4096) throw new IllegalArgumentException("Invalid exclusion count");
            String[] result = new String[size];
            for (int i = 0; i < size; i++) result[i] = buffer.readUtf(512);
            return result;
        }

        static Exclusions read(FriendlyByteBuf buffer) {
            return new Exclusions(rules(buffer), rules(buffer));
        }
    }

    public record Input(boolean held, Shape shape, Settings.Match mode, boolean tiles, boolean right, boolean reload) {
        void write(FriendlyByteBuf buffer) {
            buffer.writeBoolean(held);
            buffer.writeEnum(shape);
            buffer.writeEnum(mode);
            buffer.writeBoolean(tiles);
            buffer.writeBoolean(right);
            buffer.writeBoolean(reload);
        }

        static Input read(FriendlyByteBuf buffer) {
            return new Input(buffer.readBoolean(), buffer.readEnum(Shape.class), buffer.readEnum(Settings.Match.class), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean());
        }
    }
}
