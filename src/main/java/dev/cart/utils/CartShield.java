package dev.cart.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * A block between the player and the cart, placed to take part of the blast.
 *
 * <p>Explosion damage is scaled by how much of the player the blast can still see: vanilla casts a grid of
 * sight rays from the blast to the player's hitbox and keeps the fraction that reach it. One full block next
 * to the player cuts every ray that crosses it, so the cell worth filling is the one that cuts the most of
 * those rays - not simply the cell on the straight line to the cart, which is where the arrow itself flies.
 *
 * <p>A block in the arrow's way would stop the arrow and the cart would never explode, so every candidate is
 * checked against the arrow's path with a small clearance for the position the server sees. The arrow
 * crosses the cells next to the player on its first tick, which leaves them free only from the second tick
 * on: the block goes down in the shot tick when a cell is clear then, and one tick later otherwise, which is
 * still before the arrow's next movement reaches the cart. A cart the arrow reaches on its first tick cannot
 * be shielded at all, because there is no tick between the shot and the blast.
 */
public final class CartShield {
    /**
     * How close a block may come to the arrow's flight line. Vanilla clips the arrow as a point (its hitbox
     * is only used against entities), so the clearance is slack for the shooter position the server sees,
     * not the arrow's own width.
     */
    private static final double ARROW_CLEARANCE = 0.1;

    /** Faces in the order they are tried for the click: a floor first, then walls, then a ceiling. */
    private static final Direction[] FACES = {
        Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN
    };

    /** The face of the block the new block is clicked against, and how much of the blast it cuts. */
    public record Spot(BlockPos supportPos, Direction face, int rays) {
        /** The cell the new block fills. */
        public BlockPos cell() {
            return supportPos.relative(face);
        }

        public Vec3 hitVec() {
            return Vec3.atCenterOf(supportPos).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        }
    }

    /** A cell and how many of the blast's sight rays a block in it cuts. */
    record Choice(BlockPos pos, int rays) {
    }

    private CartShield() {
    }

    /**
     * Whether a block may be used for the shield under the selected mode. Only the selected list applies: in
     * whitelist mode an empty whitelist allows any block and a filled one allows only what it lists, and the
     * blacklist only matters in blacklist mode.
     *
     * <p>No level is touched here, so the rule can be checked without a running game.
     */
    public static boolean allowed(Block block, ShieldMode mode, List<Block> whitelist, List<Block> blacklist) {
        if (mode == ShieldMode.Blacklist) return !blacklist.contains(block);

        return whitelist.isEmpty() || whitelist.contains(block);
    }

    /**
     * The first block of the whitelist that is available, or null. Whitelist mode picks in list order, so the
     * caller only walks the list it wants to use; availability also depends on the inventory and the hotbar
     * slot the block can reach, which is the caller's call.
     *
     * <p>No level is touched here either.
     */
    public static Block firstUsable(List<Block> whitelist, Predicate<Block> available) {
        for (Block block : whitelist) {
            if (available.test(block)) return block;
        }

        return null;
    }

    /**
     * The mode a config saved before the lists became a choice means. A blacklist with no whitelist used to
     * mean "any full block except these", which is the blacklist mode; every other config keeps the default
     * whitelist mode, where an empty list means any full block.
     */
    public static ShieldMode savedMode(List<Block> whitelist, List<Block> blacklist) {
        if (whitelist.isEmpty() && !blacklist.isEmpty()) return ShieldMode.Blacklist;

        return ShieldMode.Whitelist;
    }

    /**
     * The best cell to fill for this shot, or null when no cell can take a block without touching the arrow.
     *
     * @param flight the simulated arrow positions, from {@link CartAim#flightPath}
     * @param block  the block that would be placed, for its collision shape
     */
    public static Spot find(CartSpot cart, List<Vec3> flight, BlockState block) {
        if (mc.level == null || mc.player == null) return null;

        AABB playerBox = mc.player.getBoundingBox();
        AABB cartBox = cart.cartBox();

        Choice choice = choose(cells(playerBox), playerBox, cart.blastCenter(), flight, cell -> {
            if (!mc.player.isWithinBlockInteractionRange(cell, 1.0)) return false;
            if (cell.equals(cart.railPos())) return false;

            BlockState state = mc.level.getBlockState(cell);
            if (!state.isAir() && !state.canBeReplaced()) return false;

            AABB cellBox = new AABB(cell);
            if (cellBox.intersects(cartBox)) return false;

            // No mob, player or cart standing where the block goes, and a face to click it against.
            return mc.level.isUnobstructed(block, cell, CollisionContext.empty()) && supportFace(cell) != null;
        });

        if (choice == null) return null;

        Direction face = supportFace(choice.pos());
        if (face == null) return null;

        return new Spot(choice.pos().relative(face.getOpposite()), face, choice.rays());
    }

    /** How many sight rays the blast casts at a player with this hitbox. */
    public static int sightRays(AABB playerBox) {
        return samples(playerBox).size();
    }

    /**
     * The cell that cuts the most sight rays out of the candidates that are clear of the arrow, or null.
     *
     * <p>A cell that cuts nothing is not worth a block, and the one closest to the player wins a tie: it is
     * the one the blast has the shortest run at.
     *
     * <p>No level is touched here, which is what lets the geometry be checked without a running game.
     */
    static Choice choose(List<BlockPos> cells, AABB playerBox, Vec3 blast, List<Vec3> flight, Predicate<BlockPos> placeable) {
        // The sight grid is the same for every candidate, so it is sampled once for the whole pick.
        List<Vec3> samples = samples(playerBox);
        Vec3 middle = playerBox.getCenter();
        Choice best = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos cell : cells) {
            if (!placeable.test(cell)) continue;

            AABB cellBox = new AABB(cell);
            if (cellBox.intersects(playerBox)) continue;
            if (!clearOfArrow(cellBox, flight)) continue;

            int rays = blockedRays(cellBox, samples, blast);
            if (rays == 0) continue;

            double distance = middle.distanceToSqr(Vec3.atCenterOf(cell));
            if (best != null && (rays < best.rays() || (rays == best.rays() && distance >= bestDistance))) continue;

            best = new Choice(cell, rays);
            bestDistance = distance;
        }

        return best;
    }

    /** Every cell a block could go in that borders the player's hitbox. */
    static List<BlockPos> cells(AABB playerBox) {
        BlockPos min = BlockPos.containing(playerBox.minX, playerBox.minY, playerBox.minZ);
        BlockPos max = BlockPos.containing(playerBox.maxX, playerBox.maxY, playerBox.maxZ);

        List<BlockPos> cells = new ArrayList<>();

        for (int x = min.getX() - 1; x <= max.getX() + 1; x++) {
            for (int y = min.getY() - 1; y <= max.getY() + 1; y++) {
                for (int z = min.getZ() - 1; z <= max.getZ() + 1; z++) {
                    BlockPos cell = new BlockPos(x, y, z);

                    if (new AABB(cell).intersects(playerBox)) continue;

                    cells.add(cell);
                }
            }
        }

        return cells;
    }

    /** How many of the explosion's sight rays a block in this cell would cut. */
    static int blockedRays(AABB cellBox, List<Vec3> samples, Vec3 blast) {
        int blocked = 0;

        for (Vec3 sample : samples) {
            if (cellBox.clip(sample, blast).isPresent()) blocked++;
        }

        return blocked;
    }

    /**
     * The points {@code ServerExplosion#getSeenPercent} samples the player with: a grid of at most three by
     * five by three points spread over the hitbox, offset by half a step in the axes that do not divide
     * evenly.
     */
    static List<Vec3> samples(AABB box) {
        double xStep = 1.0 / ((box.maxX - box.minX) * 2.0 + 1.0);
        double yStep = 1.0 / ((box.maxY - box.minY) * 2.0 + 1.0);
        double zStep = 1.0 / ((box.maxZ - box.minZ) * 2.0 + 1.0);

        double xOffset = (1.0 - Math.floor(1.0 / xStep) * xStep) / 2.0;
        double zOffset = (1.0 - Math.floor(1.0 / zStep) * zStep) / 2.0;

        List<Vec3> samples = new ArrayList<>();

        for (double x = 0.0; x <= 1.0; x += xStep) {
            for (double y = 0.0; y <= 1.0; y += yStep) {
                for (double z = 0.0; z <= 1.0; z += zStep) {
                    samples.add(new Vec3(
                        lerp(x, box.minX, box.maxX) + xOffset,
                        lerp(y, box.minY, box.maxY),
                        lerp(z, box.minZ, box.maxZ) + zOffset
                    ));
                }
            }
        }

        return samples;
    }

    /** Whether a block in this cell leaves the arrow's flight line clear. */
    static boolean clearOfArrow(AABB cellBox, List<Vec3> flight) {
        AABB corridor = cellBox.inflate(ARROW_CLEARANCE);

        for (int i = 1; i < flight.size(); i++) {
            if (corridor.clip(flight.get(i - 1), flight.get(i)).isPresent()) return false;
        }

        return true;
    }

    /** The face of a neighbouring block the new block can be clicked against, or null. */
    private static Direction supportFace(BlockPos cell) {
        for (Direction face : FACES) {
            BlockPos support = cell.relative(face.getOpposite());

            // The click goes on the support, so it has to be within reach as well.
            if (!mc.player.isWithinBlockInteractionRange(support, 1.0)) continue;
            if (mc.level.getBlockState(support).isFaceSturdy(mc.level, support, face)) return face;
        }

        return null;
    }

    private static double lerp(double t, double from, double to) {
        return from + (to - from) * t;
    }
}
