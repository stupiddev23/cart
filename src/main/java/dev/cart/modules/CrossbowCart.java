package dev.cart.modules;

import dev.cart.CartAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;

public class CrossbowCart extends CartModule {
    public CrossbowCart() {
        super(
            CartAddon.CATEGORY,
            "crossbow-cart",
            "Places a rail, a TNT minecart and fire in the arrow's path, then shoots the cart with a loaded crossbow.",
            false
        );
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        tick();
    }
}
