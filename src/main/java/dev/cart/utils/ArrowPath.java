package dev.cart.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Where to put the fire for a crossbow cart.
 *
 * <p>An arrow ignites when it passes through fire, so the fire has to sit in the cell the arrow crosses just
 * before the cart. Fire is lit by clicking a block next to that cell, which is usually the block below it but
 * can be any neighbour when the flame is supported by a flammable block instead.
 */
public final class ArrowPath {
    /** A cell that can hold fire, plus the block and face to click with the flint and steel. */
    public record FireSpot(BlockPos firePos, BlockPos clickedPos, Direction face) {
        public Vec3 hitVec() {
            return Vec3.atCenterOf(clickedPos).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        }
    }

    private ArrowPath() {
    }

    public static FireSpot fireSpot(CartSpot spot, Vec3 eye) {
        if (mc.level == null || mc.player == null) return null;

        Vec3 target = spot.aimPoint();
        Vec3 delta = target.subtract(eye);
        double length = delta.length();
        if (length < 1.0) return null;

        Vec3 direction = delta.scale(1.0 / length);
        AABB playerBox = mc.player.getBoundingBox();
        BlockPos previous = null;

        // Walk back from just before the cart so the first valid cell is the closest one in the path.
        for (double distance = length - 0.6; distance >= 0.5; distance -= 0.1) {
            BlockPos pos = BlockPos.containing(eye.add(direction.scale(distance)));

            if (pos.equals(spot.railPos()) || pos.equals(previous)) continue;
            previous = pos;

            if (!canHoldFire(pos, playerBox)) continue;

            BlockPos clicked = clickableNeighbour(pos);
            if (clicked == null) continue;

            return new FireSpot(pos, clicked, faceTowards(clicked, pos));
        }

        return null;
    }

    private static boolean canHoldFire(BlockPos pos, AABB playerBox) {
        if (mc.level == null) return false;
        if (!mc.level.getBlockState(pos).isAir()) return false;

        // Don't light ourselves on fire.
        if (playerBox.intersects(new AABB(pos))) return false;

        // Vanilla's own check, so a cell we picked can actually be lit.
        return BaseFireBlock.canBePlacedAt(mc.level, pos, Direction.UP);
    }

    private static BlockPos clickableNeighbour(BlockPos firePos) {
        if (mc.level == null) return null;

        BlockPos below = firePos.below();
        if (isClickable(below)) return below;

        for (Direction direction : Direction.values()) {
            BlockPos neighbour = firePos.relative(direction);
            if (isClickable(neighbour)) return neighbour;
        }

        return null;
    }

    private static boolean isClickable(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) return false;

        // Flint and steel lights these instead of placing fire, so they are useless as a fire support.
        return !CampfireBlock.canLight(state)
            && !CandleBlock.canLight(state)
            && !CandleCakeBlock.canLight(state);
    }

    private static Direction faceTowards(BlockPos from, BlockPos to) {
        for (Direction direction : Direction.values()) {
            if (from.relative(direction).equals(to)) return direction;
        }

        return Direction.UP;
    }
}
