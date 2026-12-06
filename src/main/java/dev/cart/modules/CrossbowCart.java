package dev.cart.modules;

import com.mojang.blaze3d.platform.InputConstants;
import dev.cart.CartAddon;

public class CrossbowCart extends CartModule {
    public CrossbowCart() {
        super(
            CartAddon.CATEGORY,
            "crossbow-cart",
            "Places a rail and a TNT minecart, lights a fire in the arrow's path and shoots the cart with a loaded crossbow.",
            false,
            InputConstants.KEY_H
        );
    }
}
