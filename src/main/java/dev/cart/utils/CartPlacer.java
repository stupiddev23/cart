package dev.cart.utils;

import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * The four interactions a cart needs, with the item selection and click vectors in one place.
 *
 * <p>The hit vectors matter: the server rejects a use packet whose hit location is more than one block
 * from the clicked block's centre, and the minecart item only spawns a cart when the clicked block is the
 * rail cell.
 */
public final class CartPlacer {
    private CartPlacer() {
    }

    /** Puts a rail on top of the spot's support block. */
    public static boolean placeRail(CartSpot spot, FindItemResult rail, boolean swapBack) {
        BlockPos support = spot.supportPos();
        Vec3 hitVec = new Vec3(support.getX() + 0.5, support.getY() + 0.999, support.getZ() + 0.5);

        return interact(new BlockHitResult(hitVec, Direction.UP, support, false), rail, swapBack);
    }

    /** Puts the TNT minecart on the rail that was just placed. */
    public static boolean placeCart(CartSpot spot, FindItemResult cart, boolean swapBack) {
        BlockPos railPos = spot.railPos();
        Vec3 hitVec = new Vec3(railPos.getX() + 0.5, railPos.getY() + 0.5, railPos.getZ() + 0.5);

        return interact(new BlockHitResult(hitVec, Direction.UP, railPos, false), cart, swapBack);
    }

    /** Lights the fire cell through the block next to it. */
    public static boolean placeFire(ArrowPath.FireSpot fireSpot, FindItemResult flint, boolean swapBack) {
        BlockHitResult hit = new BlockHitResult(fireSpot.hitVec(), fireSpot.face(), fireSpot.clickedPos(), false);

        return interact(hit, flint, swapBack);
    }

    /** Puts a block in the given cell by clicking the face it shares with its support block. */
    public static boolean placeBlock(CartShield.Spot spot, FindItemResult block, boolean swapBack) {
        BlockHitResult hit = new BlockHitResult(spot.hitVec(), spot.face(), spot.supportPos(), false);

        return interact(hit, block, swapBack);
    }

    public static boolean interact(BlockHitResult hit, FindItemResult item, boolean swapBack) {
        InteractionHand hand = select(item, swapBack);
        if (hand == null) return false;

        BlockUtils.interact(hit, hand, true);

        return true;
    }

    /** Uses the item as an item rather than on a block, which is how a bow or crossbow is drawn or fired. */
    public static boolean useItem(FindItemResult item, boolean swapBack) {
        InteractionHand hand = select(item, swapBack);
        if (hand == null) return false;

        mc.gameMode.useItem(mc.player, hand);

        return true;
    }

    /** Selects the item and returns the hand it is in, or null when it cannot be held. */
    public static InteractionHand select(FindItemResult item, boolean swapBack) {
        if (!item.found()) return null;

        if (item.isOffhand()) return InteractionHand.OFF_HAND;
        if (!item.isHotbar()) return null;

        return InvUtils.swap(item.slot(), swapBack) ? InteractionHand.MAIN_HAND : null;
    }
}
