package dev.cart.modules;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cart.CartAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;

public class InstaCart extends CartModule {
    public InstaCart() {
        super(
            CartAddon.CATEGORY,
            "insta-cart",
            "Draws a Flame bow, releases it and drops a rail and TNT minecart where the arrow lands.",
            true,
            InputConstants.KEY_G
        );
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        tick();
    }
}
