package com.circulation.excavation.client;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.selection.Groups;
import com.circulation.excavation.selection.Rules;
import com.circulation.excavation.selection.Tools;
import com.circulation.excavation.selection.Traversal;
import com.circulation.excavation.Settings;
import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

final class Preview {
    final Outline outline = new Outline();
    boolean visible, capped;
    IRightClickHandler action;
    private Tools.Cache checks;
    int total;
    private Traversal search;
    private Sections selection;
    private BlockPos origin, playerPos;
    private Direction direction;
    private BlockState first;
    private int found, refresh, limit, nextPublish;
    private boolean refreshing, creative;
    private Direction face;
    private ItemStack held = ItemStack.EMPTY;

    void reset() {
        visible = false;
        action = null;
        checks = null;
        search = null;
        selection = null;
        held = ItemStack.EMPTY;
        first = null;
        origin = playerPos = null;
        total = 0;
        outline.clear();
    }

    void update(Player player, BlockHitResult hit, Rules rules, Groups exclusions, Messages.Input input) {
        BlockPos pos = hit.getBlockPos();
        BlockState state = player.level().getBlockState(pos);
        IRightClickHandler selected = input.right() ? Interactions.select(player, pos, state, hit.getDirection()) : null;
        if (rules.config.maxBlocks == 0 || state.isAir() || selected == null && WorldAccess.fluid(state)
            || !Tools.available(player, rules.config) || (input.right() ? selected == null : !Tools.canMine(player, pos, state))
            || rules.blocked(state, exclusions)) {
            reset();
            return;
        }
        Direction facing = input.shape().diagonal() ? player.getDirection() : hit.getDirection();
        ItemStack tool = player.getMainHandItem();
        boolean moved = playerPos != null && !player.blockPosition().equals(playerPos);
        boolean changed = !visible || selected != action || !pos.equals(origin) || first != state
            || (selected != null && face != hit.getDirection()) || !input.shape().usesMatching() && direction != facing
            || !ItemStack.matches(held, tool) || creative != player.isCreative();
        if (changed || search == null && (player.tickCount >= refresh || moved && input.shape().usesMatching())) {
            refreshing = !changed;
            nextPublish = 1;
            face = hit.getDirection();
            creative = player.isCreative();
            if (changed) reset();
            first = state;
            action = selected;
            checks = action == null ? new Tools.Cache() : null;
            direction = facing;
            origin = pos.immutable();
            playerPos = player.blockPosition();
            if (!ItemStack.matches(held, tool)) held = tool.copy();
            WorldAccess access = new WorldAccess(player.level());
            if (!access.neighborsLoaded(pos) || !Traversal.pairAllowed(access, pos, state, rules, exclusions)) {
                reset();
                return;
            }
            visible = true;
            refresh = player.tickCount + 10;
            limit = Settings.PREVIEW.get();
            if (!player.isCreative() && action == BucketFill.INSTANCE) limit = Math.min(limit, tool.getCount());
            if (!player.isCreative() && (action == null || action.usesDurability()) && tool.isDamageableItem()) limit = Math.min(limit,
                tool.getMaxDamage() - tool.getDamageValue() - (rules.config.preserveLastDurability ? 1 : 0));
            if (limit <= 0) {
                total = 0;
                outline.clear();
                return;
            }
            search = new Traversal(player, access, origin, state, hit.getDirection(), input.shape(), rules,
                exclusions, input.mode(), input.tiles(), action);
            selection = new Sections();
            found = 0;
            select(origin, state);
        }
        if (search == null) return;
        search.access.reset();
        search.beginSlice();
        long deadline = System.nanoTime() + 1500000L;
        int steps = 0;
        while (found < limit && !search.atLimit()) {
            Traversal.Step step = search.next();
            if (step == Traversal.Step.END) break;
            if (step == Traversal.Step.TARGET && search.access.neighborsLoaded(search.position) && (action == null
                ? checks.check(player, search.position, search.state) != Tools.Mining.DENIED
                : action.preview(player, search.position, search.state, search.face)))
                select(search.position, search.state);
            if ((++steps & 15) == 0 && System.nanoTime() >= deadline) {
                if (!refreshing) {
                    total = found;
                    capped = true;
                    if (total >= nextPublish && !outline.busy()) {
                        outline.replace(selection.snapshot());
                        nextPublish = total * 2;
                    }
                }
                return;
            }
        }
        refresh = player.tickCount + 10;
        total = found;
        capped = total == Settings.PREVIEW.get() && !search.atLimit() && (action != BucketFill.INSTANCE || player.isCreative() || total < tool.getCount());
        outline.replace(selection);
        search = null;
        selection = null;
    }

    private void select(BlockPos pos, BlockState state) {
        selection.visit(pos.getX(), pos.getY(), pos.getZ());
        if (state.getBlock() instanceof DoublePlantBlock) {
            BlockPos other = Traversal.partner(pos, state);
            selection.visit(other.getX(), other.getY(), other.getZ());
        }
        found++;
    }
}
