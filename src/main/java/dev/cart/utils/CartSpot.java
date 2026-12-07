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
    /** Where the arrow should land: the middle of the minecart's hitbox, which {@link #cartBox()} returns. */
    public Vec3 aimPoint() {
        return cartBox().getCenter();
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

    /** Where the cart explodes: the minecart's own position, at the bottom of its hitbox. */
    public Vec3 blastCenter() {
        return new Vec3(railPos.getX() + 0.5, cartBox().minY, railPos.getZ() + 0.5);
    }
}
