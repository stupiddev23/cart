package dev.cart.utils;

import meteordevelopment.meteorclient.utils.player.SwingMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.Set;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Breaks the plants that stand where a cart is going.
 *
 * <p>Grass, flowers and the like are not solid, but they take the cell a rail or a fire needs, and a spot
 * with a plant in it would otherwise be refused. One left click removes them, so a cart can be dropped into
 * any grass you are aiming at instead of only onto bare ground.
 */
public final class CartClear {
    private static final double STEP = 0.25;
    private static final int MAX_BROKEN = 8;

    private CartClear() {
    }

    /** Breaks the instant-break blocks along the arrow's path and in the given cells. */
    public static void clear(Vec3 eye, Vec3 target, BlockPos... cells) {
        if (mc.level == null || mc.player == null) return;

        // The cart's own cell goes first, so the break budget is never spent before reaching it.
        Set<BlockPos> positions = new LinkedHashSet<>();
        for (BlockPos cell : cells) positions.add(cell);
        positions.addAll(path(eye, target));

        int broken = 0;

        for (BlockPos pos : positions) {
            if (broken >= MAX_BROKEN) break;
            if (breakAt(pos, eye)) broken++;
        }
    }

    /**
     * A plant that a single click removes and that has no collision of its own. Crops are left alone, since a
     * cart should not harvest somebody's farm on the way past.
     */
    public static boolean isClearable(BlockPos pos) {
        if (mc.level == null) return false;

        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty()) return false;

        if (!(state.getBlock() instanceof VegetationBlock) || state.getBlock() instanceof CropBlock) return false;

        return state.getDestroySpeed(mc.level, pos) == 0.0F && state.getCollisionShape(mc.level, pos).isEmpty();
    }

    private static boolean breakAt(BlockPos pos, Vec3 eye) {
        if (!isClearable(pos)) return false;

        Vec3 center = Vec3.atCenterOf(pos);
        Direction face = Direction.getApproximateNearest(eye.x - center.x, eye.y - center.y, eye.z - center.z);

        mc.gameMode.startDestroyBlock(pos, face);
        SwingMode.of(true).attackSwing(InteractionHand.MAIN_HAND);

        return true;
    }

    private static Set<BlockPos> path(Vec3 from, Vec3 to) {
        Set<BlockPos> positions = new LinkedHashSet<>();

        double length = from.distanceTo(to);
        int steps = Math.max(1, (int) Math.ceil(length / STEP));

        for (int i = 0; i <= steps; i++) {
            positions.add(BlockPos.containing(from.lerp(to, (double) i / steps)));
        }

        return positions;
    }
}
