package dev.cart.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A validated position for a TNT minecart setup: the cell the rail goes in, which is also the cell the
 * minecart spawns in.
 *
 * @param railPos the block position of the rail (and therefore of the minecart entity)
 */
public record CartSpot(BlockPos railPos) {
    /**
     * Where the arrow should land. A minecart on a flat rail occupies {@code y + 0.0625} to {@code y + 0.7625},
     * and on a sloped rail it is half a block higher, so aiming at {@code y + 0.65} lands inside both.
     */
    public Vec3 aimPoint() {
        return new Vec3(railPos.getX() + 0.5, railPos.getY() + 0.65, railPos.getZ() + 0.5);
    }

    /** The minecart's hitbox on a flat rail: 0.98 wide and 0.7 tall, 0.0625 above the rail block. */
    public AABB cartBox() {
        double x = railPos.getX();
        double y = railPos.getY();
        double z = railPos.getZ();

        return new AABB(x + 0.01, y + 0.0625, z + 0.01, x + 0.99, y + 0.7625, z + 0.99);
    }

    /** The block the rail is placed on. */
    public BlockPos supportPos() {
        return railPos.below();
    }
}
