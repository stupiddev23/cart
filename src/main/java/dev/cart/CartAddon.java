package dev.cart;

import com.mojang.logging.LogUtils;
import dev.cart.modules.CartKeys;
import dev.cart.modules.CrossbowCart;
import dev.cart.modules.InstaCart;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.addons.GithubRepo;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.DisplayItemUtils;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

public class CartAddon extends MeteorAddon {
    public static final Logger LOG = LogUtils.getLogger();
    public static final Category CATEGORY = new Category("Cart", () -> DisplayItemUtils.toStack(Items.TNT_MINECART));

    @Override
    public void onInitialize() {
        LOG.info("Initializing Cart");

        InstaCart insta = new InstaCart();
        CrossbowCart crossbow = new CrossbowCart();

        Modules.get().add(insta);
        Modules.get().add(crossbow);

        // The action keys and the sequence tick live in one listener subscribed for the session, so a run is
        // cleaned up even when its module is switched off or the world is left.
        MeteorClient.EVENT_BUS.subscribe(new CartKeys(insta, crossbow));
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
    }

    @Override
    public String getPackage() {
        return "dev.cart";
    }

    @Override
    public GithubRepo getRepo() {
        return new GithubRepo("stupiddev23", "cart");
    }
}
