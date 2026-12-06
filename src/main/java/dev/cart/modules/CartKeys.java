package dev.cart.modules;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.orbit.EventHandler;

/**
 * Drives the cart modules whether or not they are enabled.
 *
 * <p>A module only listens to events while it is active, but the action bind has to work with the module
 * off, so the key handling and the sequence tick live in this listener, subscribed once for the session by
 * {@code CartAddon}. Meteor unsubscribes active modules when a world is left; this listener is not a module,
 * so the action bind survives that.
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
