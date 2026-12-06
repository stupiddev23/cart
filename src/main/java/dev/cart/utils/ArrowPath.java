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

import java.util.ArrayList;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Where to put the fire for a crossbow cart.
 *
 * <p>An arrow ignites when it passes through fire, so the fire has to sit in the cell the arrow crosses just
 * before the cart. The cell is taken from the simulated arrow path rather than the straight line to the cart
 * because the arrow drops below that line over its flight, and at an angle the two are different cells. Fire
 * is lit by clicking a block next to the chosen cell, which is usually the block below it but can be any
 * neighbour when the flame is supported by a flammable block instead.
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

    /**
     * @param eye    the arrow's spawn point
     * @param aim    the solved shot, so the fire is placed on the path that shot will fly
     * @param motion the shooter's movement, which the arrow inherits
     */
    public static FireSpot fireSpot(CartSpot spot, Vec3 eye, CartAim.Aim aim, double speed, Vec3 motion) {
        if (mc.level == null || mc.player == null) return null;

        AABB playerBox = mc.player.getBoundingBox();
        List<CartAim.PathCell> cells = CartAim.pathCells(eye, spot.cartBox(), speed, motion, aim);
        List<CartAim.PathCell> candidates = new ArrayList<>();

        // The two cells nearest the cart: the one the arrow crosses deepest is the one that keeps it
        // burning when it gets there.
        for (int i = cells.size() - 1; i >= 0 && candidates.size() < 2; i--) {
            CartAim.PathCell cell = cells.get(i);

            // The cart's own cell holds the rail, so fire cannot go there.
            if (cell.pos().equals(spot.railPos())) continue;

            // A cell the arrow only clips a corner of would not keep it burning until the cart.
            if (cell.contact() < 0.2) continue;

            if (!canHoldFire(cell.pos(), playerBox)) continue;

            BlockPos clicked = clickableNeighbour(cell.pos());
            if (clicked == null || !mc.player.isWithinBlockInteractionRange(clicked, 1.0)) continue;

            candidates.add(cell);
        }

        if (candidates.isEmpty()) return null;

        CartAim.PathCell chosen = candidates.get(0);
        for (CartAim.PathCell cell : candidates) {
            if (cell.contact() > chosen.contact()) chosen = cell;
        }

        BlockPos clicked = clickableNeighbour(chosen.pos());

        return new FireSpot(chosen.pos(), clicked, faceTowards(clicked, chosen.pos()));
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
