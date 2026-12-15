package com.circulation.excavation.network;

import com.circulation.excavation.Reference;
import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.server.ServerEvents;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

public final class Messages {
    private static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel(Reference.MOD_ID);

    private Messages() {
    }

    public static void register() {
        CHANNEL.registerMessage((packet, context) -> {
            SupernovaExcavation.proxy.receive(packet.config);
            return null;
        }, Policy.class, 0, Side.CLIENT);
        CHANNEL.registerMessage((packet, context) -> {
            EntityPlayerMP player = context.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> ServerEvents.INSTANCE.input(player,
                packet.left, packet.right, packet.shape, packet.match, packet.tiles, packet.reload));
            return null;
        }, Input.class, 1, Side.SERVER);
        CHANNEL.registerMessage((packet, context) -> {
            EntityPlayerMP player = context.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> ServerEvents.INSTANCE.preferences(player, packet.blocks, packet.ores));
            return null;
        }, Exclusions.class, 2, Side.SERVER);
        CHANNEL.registerMessage((packet, context) -> {
            EntityPlayerMP player = context.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> ServerEvents.INSTANCE.undo(player));
            return null;
        }, Undo.class, 3, Side.SERVER);
    }

    public static void sync(EntityPlayerMP player, Settings.Server config) {
        Policy message = new Policy();
        message.config = config;
        CHANNEL.sendTo(message, player);
    }

    public static void input(boolean left, boolean right, boolean reload) {
        Input message = new Input();
        message.left = left;
        message.right = right;
        message.tiles = Settings.client.matchTiles;
        message.match = Settings.client.matching;
        message.shape = Settings.client.shape;
        message.reload = reload;
        CHANNEL.sendToServer(message);
    }

    public static void exclusions() {
        Exclusions message = new Exclusions();
        message.blocks = Settings.client.blockBlacklist.clone();
        message.ores = Settings.client.oreBlacklist.clone();
        CHANNEL.sendToServer(message);
    }

    public static void undo() {
        CHANNEL.sendToServer(new Undo());
    }

    private static void write(ByteBuf buffer, String[] entries) {
        ByteBufUtils.writeVarInt(buffer, entries.length, 3);
        for (String entry : entries) ByteBufUtils.writeUTF8String(buffer, entry);
    }

    private static String[] read(ByteBuf buffer) {
        int size = ByteBufUtils.readVarInt(buffer, 3);
        if (size < 0 || size > buffer.readableBytes()) throw new IllegalArgumentException("Invalid rule count");
        String[] entries = new String[size];
        for (int i = 0; i < size; i++) entries[i] = ByteBufUtils.readUTF8String(buffer);
        return entries;
    }

    public static final class Undo implements IMessage {
        @Override
        public void fromBytes(ByteBuf buffer) {
        }

        @Override
        public void toBytes(ByteBuf buffer) {
        }
    }

    public static final class Exclusions implements IMessage {
        private String[] blocks, ores;

        @Override
        public void fromBytes(ByteBuf buffer) {
            blocks = read(buffer);
            ores = read(buffer);
        }

        @Override
        public void toBytes(ByteBuf buffer) {
            write(buffer, blocks);
            write(buffer, ores);
        }
    }

    public static final class Input implements IMessage {
        private boolean left, right, tiles, reload;
        private Shape shape;
        private Settings.Match match;

        @Override
        public void fromBytes(ByteBuf buffer) {
            int flags = buffer.readUnsignedByte();
            left = (flags & 1) != 0;
            right = (flags & 2) != 0;
            tiles = (flags & 4) != 0;
            reload = (flags & 8) != 0;
            int index = buffer.readUnsignedByte();
            int mode = buffer.readUnsignedByte();
            shape = Shape.fromNetwork(index);
            match = mode < Settings.Match.values().length ? Settings.Match.values()[mode] : Settings.Match.PARTIAL;
        }

        @Override
        public void toBytes(ByteBuf buffer) {
            buffer.writeByte((left ? 1 : 0) | (right ? 2 : 0) | (tiles ? 4 : 0) | (reload ? 8 : 0));
            buffer.writeByte(shape.networkId);
            buffer.writeByte(match.ordinal());
        }
    }

    public static final class Policy implements IMessage {
        private Settings.Server config;

        @Override
        public void fromBytes(ByteBuf buffer) {
            config = new Settings.Server();
            config.maxBlocks = buffer.readUnsignedShort();
            config.distance = buffer.readUnsignedByte();
            config.smallTunnelLength = buffer.readUnsignedShort();
            config.largeTunnelLength = buffer.readUnsignedShort();
            config.exhaustionThousandths = buffer.readUnsignedShort();
            config.preserveLastDurability = buffer.readBoolean();
            config.spawnDrops = buffer.readBoolean();
            config.singleCropHarvest = buffer.readBoolean();
            config.tickBudgetMillis = buffer.readInt();
            config.mergedOres = read(buffer);
            config.mergedBlocks = read(buffer);
            if (buffer.isReadable()) {
                config.blockBlacklist = read(buffer);
                config.oreBlacklist = read(buffer);
            }
            config.blastRadius = buffer.isReadable() ? buffer.readUnsignedByte() : 0;
            if (buffer.isReadable()) config.maxBlocks = ByteBufUtils.readVarInt(buffer, 3);
            config.applyLimits();
        }

        @Override
        public void toBytes(ByteBuf buffer) {
            buffer.writeShort(Math.min(config.maxBlocks, 65535));
            buffer.writeByte(config.distance);
            buffer.writeShort(config.smallTunnelLength);
            buffer.writeShort(config.largeTunnelLength);
            buffer.writeShort(config.exhaustionThousandths);
            buffer.writeBoolean(config.preserveLastDurability);
            buffer.writeBoolean(config.spawnDrops);
            buffer.writeBoolean(config.singleCropHarvest);
            buffer.writeInt(config.tickBudgetMillis);
            write(buffer, config.mergedOres);
            write(buffer, config.mergedBlocks);
            write(buffer, config.blockBlacklist);
            write(buffer, config.oreBlacklist);
            buffer.writeByte(config.blastRadius);
            if (config.maxBlocks > 65535) ByteBufUtils.writeVarInt(buffer, config.maxBlocks, 3);
        }
    }
}
