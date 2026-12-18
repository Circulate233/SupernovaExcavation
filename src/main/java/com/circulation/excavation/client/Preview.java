package com.circulation.excavation.client;

import org.jetbrains.annotations.NotNull;

import com.circulation.excavation.Settings;
import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.selection.Groups;
import com.circulation.excavation.selection.Rules;
import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.selection.TargetBatch;
import com.circulation.excavation.selection.Tools;
import com.circulation.excavation.selection.Traversal;
import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.IWorldEventListener;
import net.minecraft.world.World;

final class Preview implements IWorldEventListener {
    final Outline outline = new Outline();
    private final TargetBatch targets = new TargetBatch();
    private final BlockPos.MutableBlockPos playerOrigin = new BlockPos.MutableBlockPos();
    IRightClickHandler action;
    int total;
    boolean capped;
    boolean visible;
    private WorldAccess access;
    private Sections visited;
    private Sections selected;
    private Traversal pending;
    private Tools.Cache checks;
    private int durability, found, nextPublish;
    private int blastRadius;
    private BlockPos origin;
    private EnumFacing face;
    private EnumFacing horizontalFacing;
    private Shape shape;
    private IBlockState first;
    private ItemStack held = ItemStack.EMPTY;
    private boolean invalidated, refreshRequested, refreshing;
    private boolean right, creative;

    void reset() {
        targets.clear();
        if (access != null) access.world.removeEventListener(this);
        access = null;
        origin = null;
        visited = null;
        selected = null;
        pending = null;
        checks = null;
        action = null;
        first = null;
        held = ItemStack.EMPTY;
        visible = false;
        total = 0;
        capped = refreshRequested = refreshing = false;
        invalidated = true;
        outline.clear();
    }

    void update(Minecraft mc, Rules rules, Groups exclusions, boolean use) {
        EntityPlayer player = mc.player;
        RayTraceResult source = use ? BucketFill.trace(player) : null;
        RayTraceResult hit = source != null ? source : mc.objectMouseOver;
        if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK || hit.sideHit == null
            || rules.config.maxBlocks == 0 || !Tools.available(player, rules.config)) {
            visible = false;
            return;
        }
        if (access == null || access.world != mc.world) {
            reset();
            access = new WorldAccess(mc.world);
            mc.world.addEventListener(this);
        }
        access.reset();
        BlockPos pos = hit.getBlockPos();
        IBlockState state = access.state(pos);
        ItemStack stack = player.getHeldItemMainhand();
        if (state == null || access.air(pos, state) || WorldAccess.fluid(state) == (source == null) || rules.blocked(state, exclusions)
            || !Traversal.pairAllowed(access, pos, state, rules, exclusions) || !access.neighborsLoaded(pos)) {
            visible = false;
            return;
        }
        IRightClickHandler handler = use ? Interactions.select(player, pos, state, hit.sideHit) : null;
        if (use && handler == null) {
            visible = false;
            return;
        }
        boolean sameTool = ItemStack.areItemStacksEqual(stack, held);
        EnumFacing facing = Settings.client.shape.diagonal() ? player.getHorizontalFacing() : null;
        boolean sameTarget = visible && !invalidated && first == state && pos.equals(origin) && use == right
            && handler == action && Settings.client.shape == shape && sameTool && creative == player.isCreative()
            && horizontalFacing == facing && (face == hit.sideHit || !use && (shape.usesMatching() || shape.diagonal()));
        if (sameTarget) {
            if (pending != null) {
                advance(player, rules.config);
                return;
            }
            if (!refreshRequested && (blastRadius > 0 || !shape.usesMatching() || samePlayerBlock(player))) return;
        }
        checks = use ? null : new Tools.Cache();
        if (!use && checks.check(player, pos, state) == Tools.Mining.DENIED) {
            visible = false;
            return;
        }
        first = state;
        creative = player.isCreative();
        shape = Settings.client.shape;
        right = use;
        action = handler;
        origin = pos;
        playerOrigin.setPos(player);
        face = hit.sideHit;
        horizontalFacing = facing;
        if (!sameTool) held = stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
        invalidated = refreshRequested = false;
        refreshing = sameTarget;
        visible = true;
        found = 0;
        nextPublish = 1;
        targets.clear();
        pending = null;
        selected = null;
        int display = Settings.client.previewLimit;
        if (!sameTarget || display == 0) {
            total = 0;
            capped = false;
            outline.clear();
        }
        if (display == 0) {
            visited = null;
            return;
        }
        durability = Integer.MAX_VALUE;
        if (!player.isCreative() && handler == BucketFill.INSTANCE) durability = stack.getCount();
        if (!player.isCreative() && stack.isItemStackDamageable() && (handler == null || handler.usesDurability()))
            durability = stack.getMaxDamage() - stack.getItemDamage() - (rules.config.preserveLastDurability ? 1 : 0);
        pending = new Traversal(player, access, pos, first, face, shape, rules, exclusions,
            Settings.client.matching, Settings.client.matchTiles, handler);
        visited = pending.visited;
        blastRadius = pending.blastRadius();
        selected = new Sections();
        select(player, pos, state, true);
        advance(player, rules.config);
    }

    private boolean samePlayerBlock(EntityPlayer player) {
        return playerOrigin.getX() == MathHelper.floor(player.posX)
            && playerOrigin.getY() == MathHelper.floor(player.posY)
            && playerOrigin.getZ() == MathHelper.floor(player.posZ);
    }

    private void select(EntityPlayer player, BlockPos current, IBlockState state, boolean origin) {
        if (!access.neighborsLoaded(current)) return;
        if (action == null) {
            if (!origin && checks.check(player, current, state) == Tools.Mining.DENIED) return;
        } else if (!action.preview(player, current, state, face)) return;
        selected.visit(current.getX(), current.getY(), current.getZ());
        if (state.getBlock() instanceof BlockDoublePlant) {
            BlockPos pair = Traversal.partner(current, state);
            selected.visit(pair.getX(), pair.getY(), pair.getZ());
        }
        found++;
    }

    private void advance(EntityPlayer player, Settings.Server config) {
        long deadline = System.nanoTime() + 1500000L;
        int display = Settings.client.previewLimit;
        int limit = Math.min(durability, display);
        pending.beginSlice();
        while (found < limit && !pending.atLimit()) {
            targets.scan(pending, Math.min(64, limit - found), deadline, deadline);
            while (targets.size() > 0) {
                IBlockState state = targets.state();
                select(player, targets.remove(), state, false);
            }
            if (targets.exhausted() || found >= limit) break;
            if (System.nanoTime() - deadline >= 0) {
                if (refreshing) return;
                total = found;
                capped = true;
                if (total >= nextPublish && !outline.busy()) {
                    outline.replace(selected.snapshot());
                    nextPublish = total * 2;
                }
                return;
            }
        }
        total = found;
        capped = total >= display && total < durability && pending.count < config.maxBlocks;
        outline.replace(selected);
        pending = null;
        selected = null;
    }

    void invalidate() {
        invalidated = true;
    }

    @Override
    public void notifyBlockUpdate(@NotNull World world, @NotNull BlockPos pos, @NotNull IBlockState old, @NotNull IBlockState state, int flags) {
        if (invalidated || refreshRequested || visited == null) return;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (blastRadius != 0) {
            refreshRequested = intersectsBlast(x, y, z, x, y, z);
            return;
        }
        if (!right && shape.usesMatching() && Settings.client.matching != Settings.Match.STRICT) {
            if (!visited.contains(x, y, z) || old == state && !state.getBlock().hasTileEntity(state)) return;
            if ((old.getBlock() == Blocks.AIR || WorldAccess.fluid(old))
                && (state.getBlock() == Blocks.AIR || WorldAccess.fluid(state))) return;
            refreshRequested = true;
        } else if (visited.hasSection(x, y, z)) refreshRequested = true;
    }

    @Override
    public void markBlockRangeForRenderUpdate(int x1, int y1, int z1, int x2, int y2, int z2) {
        if (!invalidated && !refreshRequested && visited != null)
            refreshRequested = blastRadius != 0 ? intersectsBlast(x1, y1, z1, x2, y2, z2)
                : visited.intersects(x1, y1, z1, x2, y2, z2);
    }

    private boolean intersectsBlast(int x1, int y1, int z1, int x2, int y2, int z2) {
        return x1 <= origin.getX() + blastRadius && x2 >= origin.getX() - blastRadius
            && y1 <= origin.getY() + blastRadius && y2 >= origin.getY() - blastRadius
            && z1 <= origin.getZ() + blastRadius && z2 >= origin.getZ() - blastRadius;
    }

    @Override
    public void notifyLightSet(@NotNull BlockPos pos) {
    }

    @Override
    public void playSoundToAllNearExcept(EntityPlayer player, @NotNull SoundEvent sound, @NotNull SoundCategory category,
                                         double x, double y, double z, float volume, float pitch) {
    }

    @Override
    public void playRecord(@NotNull SoundEvent sound, @NotNull BlockPos pos) {
    }

    @Override
    public void spawnParticle(int id, boolean ignore, double x, double y, double z, double a, double b, double c, int @NotNull ... args) {
    }

    @Override
    public void spawnParticle(int id, boolean ignore, boolean min, double x, double y, double z, double a, double b, double c, int @NotNull ... args) {
    }

    @Override
    public void onEntityAdded(@NotNull Entity entity) {
    }

    @Override
    public void onEntityRemoved(@NotNull Entity entity) {
    }

    @Override
    public void broadcastSound(int id, @NotNull BlockPos pos, int data) {
    }

    @Override
    public void playEvent(@NotNull EntityPlayer player, int id, @NotNull BlockPos pos, int data) {
    }

    @Override
    public void sendBlockBreakProgress(int breaker, @NotNull BlockPos pos, int progress) {
    }
}
