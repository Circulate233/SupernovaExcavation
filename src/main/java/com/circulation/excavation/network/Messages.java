package com.circulation.excavation.network;

import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.server.ServerEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.config.ConfigTracker;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.IOException;
import java.nio.file.Files;

public final class Messages {
    private static final String CONFIG = SupernovaExcavation.ID + "-server.toml";

    private Messages() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(SupernovaExcavation.ID, path));
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Input.TYPE, StreamCodec.ofMember(Input::write, Input::read), (input, context) ->
            ServerEvents.INSTANCE.input((ServerPlayer) context.player(), input.held && !input.right, input.held && input.right,
                input.shape, input.mode, input.tiles, input.reload));
        registrar.playToServer(Undo.TYPE, StreamCodec.unit(new Undo()), (request, context) ->
            ServerEvents.INSTANCE.undo((ServerPlayer) context.player()));
        registrar.playToServer(Exclusions.TYPE, StreamCodec.ofMember(Exclusions::write, Exclusions::read), (request, context) ->
            ServerEvents.INSTANCE.preferences((ServerPlayer) context.player(), request.blocks, request.tags));
        registrar.playToClient(RulesUpdate.TYPE, StreamCodec.of((buffer, update) -> buffer.writeByteArray(update.data),
            buffer -> new RulesUpdate(buffer.readByteArray(1048576))), (update, context) ->
                ConfigTracker.acceptSyncedConfig(ModConfigs.getFileMap().get(CONFIG), update.data));
    }

    public static void send(CustomPacketPayload input) {
        PacketDistributor.sendToServer(input);
    }

    public static void sync(MinecraftServer server) {
        if (server.getPlayerCount() == 0) return;
        try {
            RulesUpdate packet = null;
            for (var player : server.getPlayerList().getPlayers()) {
                if (player.connection.getConnection().isMemoryConnection()) continue;
                if (packet == null) packet = new RulesUpdate(Files.readAllBytes(ModConfigs.getFileMap().get(CONFIG).getFullPath()));
                PacketDistributor.sendToPlayer(player, packet);
            }
        } catch (IOException error) {
            SupernovaExcavation.LOGGER.error("Unable to sync server configuration", error);
        }
    }

    private record RulesUpdate(byte[] data) implements CustomPacketPayload {
        static final Type<RulesUpdate> TYPE = id("rules");

        @Override
        public Type<RulesUpdate> type() {
            return TYPE;
        }
    }

    public record Undo() implements CustomPacketPayload {
        static final Type<Undo> TYPE = id("undo");

        @Override
        public Type<Undo> type() {
            return TYPE;
        }
    }

    public record Exclusions(String[] blocks, String[] tags) implements CustomPacketPayload {
        static final Type<Exclusions> TYPE = id("exclusions");

        @Override
        public Type<Exclusions> type() {
            return TYPE;
        }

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

    public record Input(boolean held, Shape shape, Settings.Match mode, boolean tiles, boolean right, boolean reload) implements CustomPacketPayload {
        static final Type<Input> TYPE = id("controls");

        @Override
        public Type<Input> type() {
            return TYPE;
        }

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
