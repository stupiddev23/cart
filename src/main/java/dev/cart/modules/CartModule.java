package dev.cart.modules;

import dev.cart.utils.ArrowPath;
import dev.cart.utils.CartAim;
import dev.cart.utils.CartPlacer;
import dev.cart.utils.CartSpot;
import dev.cart.utils.CartSpotFinder;
import dev.cart.utils.TargetMode;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.entity.SortPriority;
import meteordevelopment.meteorclient.utils.entity.TargetUtils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Shared one-shot cart sequence.
 *
 * <p>A human cart is two hotbar switches, two clicks and a reaction after the shot. This works the spot and
 * the aim out before any packet is sent and does both placements in the tick the bow is released, so the
 * cart exists before the arrow's first movement tick.
 */
public abstract class CartModule extends Module {
    private enum Stage {
        IDLE,
        PREPARE,
        DRAW,
        PLACE_SETUP,
        WAIT_SETUP,
        PLACE_FIRE,
        WAIT_FIRE,
        SHOOT
    }

    private static final int ROTATION_PRIORITY = 100;
    private static final int BOW_FULL_CHARGE = 20;
    private static final int INSTA_CONFIRM_LIMIT = 10;

    /** Set once by the subclass constructor. */
    private boolean insta;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTarget = settings.createGroup("Target");
    private final SettingGroup sgSafety = settings.createGroup("Safety");
    private final SettingGroup sgAdvanced = settings.createGroup("Advanced");

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("rotate")
        .description("Server-side rotates to the cart spot and the shot so you do not have to aim.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> swapBack = sgGeneral.add(new BoolSetting.Builder()
        .name("swap-back")
        .description("Restores your selected hotbar slot after every item use.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> placeRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("place-range")
        .description("Maximum distance from your eyes when placing the rail, the cart and the fire.")
        .defaultValue(4.5)
        .range(1.0, 6.0)
        .sliderRange(2.0, 4.5)
        .build()
    );

    private final Setting<TargetMode> targetMode = sgTarget.add(new EnumSetting.Builder<TargetMode>()
        .name("target")
        .description("Enemy picks the best spot next to the closest player, Look uses the block you aim at.")
        .defaultValue(TargetMode.Enemy)
        .build()
    );

    private final Setting<Double> enemyRange = sgTarget.add(new DoubleSetting.Builder()
        .name("enemy-range")
        .description("How far away to look for a player to cart.")
        .defaultValue(6.0)
        .range(1.0, 16.0)
        .sliderRange(2.0, 10.0)
        .build()
    );

    private final Setting<Double> cartDistance = sgTarget.add(new DoubleSetting.Builder()
        .name("cart-distance")
        .description("Maximum distance between the cart and the target player.")
        .defaultValue(2.0)
        .range(0.5, 5.0)
        .sliderRange(1.0, 4.0)
        .build()
    );

    private final Setting<Double> selfDistance = sgSafety.add(new DoubleSetting.Builder()
        .name("self-distance")
        .description("Never place a cart closer than this to yourself. Set to 0 to disable.")
        .defaultValue(2.0)
        .range(0.0, 8.0)
        .sliderRange(0.0, 6.0)
        .build()
    );

    private final Setting<Integer> confirmTimeout = sgAdvanced.add(new IntSetting.Builder()
        .name("confirm-timeout")
        .description("Ticks to wait for the server to confirm a placement before giving up.")
        .defaultValue(20)
        .range(1, 100)
        .sliderRange(5, 40)
        .build()
    );

    private Stage stage = Stage.IDLE;
    private CartSpot spot;
    private BlockPos firePos;
    private boolean holdingUseKey;
    private String spotError = "No cart spot found.";
    private int ticks;
    private int cartAttempts;

    protected CartModule(Category category, String name, String description, boolean insta) {
        super(category, name, description);

        this.insta = insta;
    }

    @Override
    public void onActivate() {
        stage = Stage.PREPARE;
        spot = null;
        firePos = null;
        ticks = 0;
        cartAttempts = 0;
        holdingUseKey = false;
    }

    @Override
    public void onDeactivate() {
        stage = Stage.IDLE;
        spot = null;
        firePos = null;

        // The bow is only released by vanilla while the use key is held, so a cancelled draw has to be
        // released here or the player stays slowed with the item in use.
        if (holdingUseKey) {
            holdingUseKey = false;
            mc.options.keyUse.setDown(false);

            if (mc.player != null && mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
        }

        if (mc.player != null && InvUtils.previousSlot != -1) InvUtils.swapBack();
    }

    /** Called from the subclass' {@link TickEvent.Pre} handler. */
    protected void tick() {
        if (!Utils.canUpdate() || mc.player == null || mc.level == null) {
            stop();
            return;
        }

        switch (stage) {
            case PREPARE -> prepare();
            case DRAW -> draw();
            case PLACE_SETUP -> {
                placeSetup(true);

                ticks = 0;
                if (isActive()) stage = Stage.WAIT_SETUP;
            }
            case WAIT_SETUP -> waitSetup();
            case PLACE_FIRE -> placeFire();
            case WAIT_FIRE -> waitFire();
            case SHOOT -> shoot();
            default -> {
            }
        }
    }

    //region Sequence

    private void prepare() {
        // Meteor re-activates modules that were saved as active when a world is joined, which must never
        // fire a cart by itself.
        if (mc.player.tickCount < 20) {
            stop();
            return;
        }

        if (mc.gui.screen() != null) {
            fail("Close the current screen first.");
            return;
        }

        String problem = loadoutProblem();
        if (problem != null) {
            fail(problem);
            return;
        }

        spot = findSpot();
        if (spot == null) {
            fail(spotError);
            return;
        }

        ticks = 0;
        cartAttempts = 0;

        if (insta) startDraw();
        else stage = Stage.PLACE_SETUP;
    }

    private void draw() {
        if (!mc.player.isUsingItem() || !mc.player.getUseItem().is(Items.BOW)) {
            fail("The bow is no longer being drawn.");
            return;
        }

        if (mc.player.getTicksUsingItem() < BOW_FULL_CHARGE) return;

        // Charge takes a second and players move, so the spot is picked again right before the shot.
        CartSpot fresh = findSpot();
        if (fresh == null) {
            fail(spotError);
            return;
        }

        spot = fresh;

        Vec3 eye = arrowOrigin();
        Vec3 target = spot.aimPoint();
        double yaw = CartAim.yawTo(eye, target);
        double pitch = CartAim.pitchTo(eye, target, CartAim.BOW_SPEED);

        Runnable action = () -> {
            releaseBow();

            // Same tick as the release: the cart has to exist before the arrow's first movement tick.
            placeSetup(false);
        };

        if (rotate.get()) Rotations.rotate(yaw, pitch, ROTATION_PRIORITY, action);
        else action.run();

        ticks = 0;
        if (isActive()) stage = Stage.WAIT_SETUP;
    }

    private void placeSetup(boolean rotateToSpot) {
        if (rotateToSpot) {
            // Crossbow Cart places a tick after it was triggered, so the spot is picked again here.
            CartSpot fresh = findSpot();
            if (fresh == null) {
                fail(spotError);
                return;
            }

            spot = fresh;
        }

        if (!spotStillValid()) {
            fail("The cart spot is no longer valid.");
            return;
        }

        CartSpot target = spot;
        BlockPos support = target.supportPos();
        Vec3 hitVec = new Vec3(support.getX() + 0.5, support.getY() + 0.999, support.getZ() + 0.5);

        Runnable action = () -> {
            if (!CartPlacer.placeRail(target, swapBack.get())) {
                fail("No rails in your hotbar.");
                return;
            }

            if (!CartPlacer.placeCart(target, swapBack.get())) {
                fail("No TNT minecarts in your hotbar.");
                return;
            }

            if (swapBack.get()) InvUtils.swapBack();
        };

        if (rotateToSpot && rotate.get()) {
            Rotations.rotate(Rotations.getYaw(hitVec), Rotations.getPitch(hitVec), ROTATION_PRIORITY, action);
        } else {
            action.run();
        }
    }

    private void waitSetup() {
        BlockPos railPos = spot.railPos();
        boolean rail = isRail(railPos);
        boolean cart = hasCart(railPos);

        if (rail && cart) {
            afterSetup();
            return;
        }

        // An insta cart cannot wait long, the arrow is already in the air.
        int limit = insta ? Math.min(confirmTimeout.get(), INSTA_CONFIRM_LIMIT) : confirmTimeout.get();
        if (ticks++ < limit) return;

        if (rail && !cart && cartAttempts == 0 && spotStillValid()) {
            cartAttempts++;
            ticks = 0;

            if (CartPlacer.placeCart(spot, swapBack.get())) {
                if (swapBack.get()) InvUtils.swapBack();
                return;
            }
        }

        if (insta) {
            warning("The cart placement was not confirmed, the arrow probably missed.");
            stop();
        } else {
            fail("The server did not confirm the cart setup.");
        }
    }

    private void afterSetup() {
        ticks = 0;
        cartAttempts = 0;

        if (insta) stop();
        else stage = Stage.PLACE_FIRE;
    }

    private void placeFire() {
        if (spot == null || !isRail(spot.railPos()) || !hasCart(spot.railPos())) {
            fail("The cart disappeared before the shot.");
            return;
        }

        Vec3 eye = mc.player.getEyePosition();
        if (!CartSpotFinder.hasLineOfSight(eye, spot)) {
            fail("The cart is no longer visible.");
            return;
        }

        ArrowPath.FireSpot fireSpot = ArrowPath.fireSpot(spot, eye);
        if (fireSpot == null) {
            fail("No room for fire in the arrow's path.");
            return;
        }

        firePos = fireSpot.firePos();

        if (!InvUtils.findInHotbar(Items.FLINT_AND_STEEL).found()) {
            fail("No flint and steel in your hotbar.");
            return;
        }

        Vec3 hitVec = fireSpot.hitVec();

        Runnable action = () -> {
            CartPlacer.placeFire(fireSpot, swapBack.get());

            if (swapBack.get()) InvUtils.swapBack();
        };

        if (rotate.get()) Rotations.rotate(Rotations.getYaw(hitVec), Rotations.getPitch(hitVec), ROTATION_PRIORITY, action);
        else action.run();

        ticks = 0;
        stage = Stage.WAIT_FIRE;
    }

    private void waitFire() {
        if (firePos != null && mc.level.getBlockState(firePos).getBlock() == Blocks.FIRE) {
            ticks = 0;
            stage = Stage.SHOOT;
            return;
        }

        if (ticks++ >= confirmTimeout.get()) fail("The server did not confirm the fire placement.");
    }

    private void shoot() {
        if (spot == null) {
            stop();
            return;
        }

        FindItemResult crossbow = InvUtils.findInHotbar(this::isLoadedCrossbow);
        if (!crossbow.found()) {
            fail("No loaded crossbow in your hotbar.");
            return;
        }

        Vec3 eye = arrowOrigin();
        Vec3 target = spot.aimPoint();
        double yaw = CartAim.yawTo(eye, target);
        double pitch = CartAim.pitchTo(eye, target, CartAim.CROSSBOW_SPEED);

        Runnable shot = () -> {
            if (!CartPlacer.useItem(crossbow, swapBack.get())) return;

            if (swapBack.get()) InvUtils.swapBack();
        };

        if (rotate.get()) Rotations.rotate(yaw, pitch, ROTATION_PRIORITY, shot);
        else shot.run();

        stop();
    }

    //endregion

    //region Setup

    private void startDraw() {
        FindItemResult bow = InvUtils.findInHotbar(Items.BOW);
        if (!bow.found()) {
            fail("No bow in your hotbar.");
            return;
        }

        InteractionHand hand = CartPlacer.select(bow, swapBack.get());
        if (hand == null) {
            fail("Could not select the bow.");
            return;
        }

        if (!mc.player.isUsingItem()) {
            boolean holdingBow = (hand == InteractionHand.MAIN_HAND ? mc.player.getMainHandItem() : mc.player.getOffhandItem()).is(Items.BOW);
            if (!holdingBow) {
                fail("Could not put the bow in your hand.");
                return;
            }

            // Vanilla releases any item use while the use key is not down, so a draw started from a
            // packet would be cancelled on the next tick without holding the key (same trick as BowSpam).
            if (!mc.options.keyUse.isDown()) {
                holdingUseKey = true;
                mc.options.keyUse.setDown(true);
            }

            mc.gameMode.useItem(mc.player, hand);
        }

        stage = Stage.DRAW;
    }

    private String loadoutProblem() {
        if (!InvUtils.findInHotbar(Items.RAIL).found()) return "No rails in your hotbar.";
        if (!InvUtils.findInHotbar(Items.TNT_MINECART).found()) return "No TNT minecarts in your hotbar.";

        if (insta) {
            FindItemResult bow = InvUtils.findInHotbar(Items.BOW);
            if (!bow.found()) return "No bow in your hotbar.";
            if (!hasArrows()) return "No arrows left to shoot.";

            ItemStack bowStack = bow.isOffhand() ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(bow.slot());
            if (Utils.getEnchantmentLevel(bowStack, Enchantments.FLAME) == 0) {
                warning("Your bow has no Flame enchantment, so the cart will not ignite.");
            }
        } else {
            if (!InvUtils.findInHotbar(this::isLoadedCrossbow).found()) return "No loaded crossbow in your hotbar.";
            if (!InvUtils.findInHotbar(Items.FLINT_AND_STEEL).found()) return "No flint and steel in your hotbar.";
        }

        return null;
    }

    private CartSpot findSpot() {
        if (targetMode.get() == TargetMode.Enemy) {
            Player target = TargetUtils.getPlayerTarget(enemyRange.get(), SortPriority.LowestDistance);

            if (target == null) {
                spotError = "No player within enemy range.";
                return null;
            }

            CartSpot found = CartSpotFinder.nearEntity(target, cartDistance.get(), placeRange.get(), selfDistance.get());
            if (found == null) spotError = "No placeable spot next to " + target.getName().getString() + ".";
            return found;
        }

        CartSpot found = CartSpotFinder.fromCrosshair(placeRange.get(), selfDistance.get());
        if (found == null) {
            spotError = "Look at the top of a solid block within reach with room for a rail and a cart.";
        }

        return found;
    }

    private boolean spotStillValid() {
        return spot != null && CartSpotFinder.isValid(spot.railPos(), placeRange.get(), selfDistance.get());
    }

    private void releaseBow() {
        if (holdingUseKey) {
            holdingUseKey = false;
            mc.options.keyUse.setDown(false);
        }

        if (mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
    }

    /** Arrows spawn ten centimetres below the eyes, which matters over a two block shot. */
    private Vec3 arrowOrigin() {
        return mc.player.getEyePosition().add(0, -0.1, 0);
    }

    private boolean hasArrows() {
        return mc.player.getAbilities().instabuild
            || InvUtils.find(stack -> stack.getItem() instanceof ArrowItem).found();
    }

    private boolean isLoadedCrossbow(ItemStack stack) {
        return stack.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(stack);
    }

    //endregion

    //region World state

    private boolean isRail(BlockPos pos) {
        return mc.level.getBlockState(pos).getBlock() instanceof BaseRailBlock;
    }

    private boolean hasCart(BlockPos railPos) {
        List<Entity> entities = mc.level.getEntities(mc.player, new AABB(railPos));

        for (Entity entity : entities) {
            if (entity instanceof MinecartTNT) return true;
        }

        return false;
    }

    //endregion

    //region State

    private void fail(String message) {
        error(message);
        stop();
    }

    private void stop() {
        stage = Stage.IDLE;
        spot = null;
        firePos = null;

        if (isActive()) toggle();
    }

    //endregion
}
