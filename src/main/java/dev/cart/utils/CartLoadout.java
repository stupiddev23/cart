package dev.cart.utils;

import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Puts the items a cart needs into hotbar slots, taking them from anywhere in the inventory.
 *
 * <p>{@link InvUtils#find} covers the whole inventory and {@link InvUtils#quickSwap()} swaps a stack into
 * the hotbar, which is how an item that is not on the bar can still be used. Every swap is recorded, so
 * {@link #restore()} can put the hotbar back the way it was once the cart is done.
 */
public final class CartLoadout {
    private static final int HOTBAR_SLOTS = 9;
    private static final FindItemResult NOT_FOUND = new FindItemResult(-1, 0);

    private record Move(int hotbar, int inventory) {
    }

    private final List<Move> moves = new ArrayList<>();
    private final boolean[] claimed = new boolean[HOTBAR_SLOTS];

    /** The first matching stack in the hotbar or the offhand, moving one in from the inventory if needed. */
    public FindItemResult ensure(Item item) {
        return ensure(stack -> stack.is(item));
    }

    public FindItemResult ensure(Predicate<ItemStack> predicate) {
        FindItemResult inHotbar = InvUtils.findInHotbar(predicate);
        if (inHotbar.found()) {
            if (inHotbar.isHotbar()) claimed[inHotbar.slot()] = true;
            return inHotbar;
        }

        FindItemResult inInventory = InvUtils.find(predicate, SlotUtils.MAIN_START, SlotUtils.MAIN_END);
        if (!inInventory.found()) return NOT_FOUND;

        int slot = chooseHotbarSlot(claimed, emptySlots(), mc.player.getInventory().getSelectedSlot());
        if (slot == -1) return NOT_FOUND;

        InvUtils.quickSwap().fromId(slot).to(inInventory.slot());

        moves.add(new Move(slot, inInventory.slot()));
        claimed[slot] = true;

        return new FindItemResult(slot, inInventory.count());
    }

    /** Swaps every moved stack back where it came from, including stacks that were used on the way. */
    public void restore() {
        if (mc.player == null || mc.getConnection() == null) {
            moves.clear();
            return;
        }

        for (int i = moves.size() - 1; i >= 0; i--) {
            Move move = moves.get(i);
            InvUtils.quickSwap().fromId(move.hotbar()).to(move.inventory());
        }

        moves.clear();
    }

    private boolean[] emptySlots() {
        boolean[] empty = new boolean[HOTBAR_SLOTS];
        for (int i = 0; i < HOTBAR_SLOTS; i++) empty[i] = mc.player.getInventory().getItem(i).isEmpty();
        return empty;
    }

    /**
     * Picks a hotbar slot to take over: an empty one first, otherwise the highest slot the sequence is not
     * using, never the one the player has selected.
     */
    static int chooseHotbarSlot(boolean[] used, boolean[] empty, int selected) {
        for (int i = 0; i < HOTBAR_SLOTS; i++) {
            if (!used[i] && empty[i]) return i;
        }

        for (int i = HOTBAR_SLOTS - 1; i >= 0; i--) {
            if (!used[i] && i != selected) return i;
        }

        return -1;
    }
}
