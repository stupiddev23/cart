package dev.cart.modules;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.orbit.EventHandler;

/**
 * Drives the cart modules' action keys and sequence tick.
 *
 * <p>The action itself only runs while its module is on, but the key handling and the sequence tick live in
 * this listener, subscribed once for the session by {@code CartAddon}. Meteor unsubscribes modules when a
 * world is left, and this listener still sees the leave, so nothing stays released or swapped.
 */
public final class CartKeys {
    private final CartModule[] modules;

    public CartKeys(CartModule... modules) {
        this.modules = modules;
    }

    @EventHandler
    private void onKey(KeyInputEvent event) {
        if (event.action != KeyAction.Press) return;
        for (CartModule module : modules) module.onActionKey(event.input);
    }

    @EventHandler
    private void onMouseClick(MouseClickEvent event) {
        if (event.action != KeyAction.Press) return;
        for (CartModule module : modules) module.onActionClick(event.input);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        for (CartModule module : modules) module.tick();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        for (CartModule module : modules) module.cancel();
    }
}
