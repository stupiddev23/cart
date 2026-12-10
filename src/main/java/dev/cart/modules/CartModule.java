package dev.cart.modules;

import dev.cart.utils.ArrowPath;
import dev.cart.utils.CartAim;
import dev.cart.utils.CartClear;
import dev.cart.utils.CartLoadout;
import dev.cart.utils.CartPlacer;
import dev.cart.utils.CartShield;
import dev.cart.utils.CartSpot;
import dev.cart.utils.CartSpotFinder;
import dev.cart.utils.ShieldMode;
import dev.cart.utils.TargetMode;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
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
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Shared cart sequence, fired by the action bind.
 *
 * <p>The module is the arm switch: while it is on, each press of the action bind runs one cart, and while it
 * is off the key does nothing. Turning the module on does not place anything by itself.
 *
 * <p>A human cart is two hotbar switches, two clicks and a reaction after the shot. This works the spot and
 * the aim out before any packet is sent and does both placements in the tick the bow is released, so the
 * cart exists before the arrow's first movement tick. The crossbow places in the tick the action fires and
 * sends the flame and the bolt together in the tick the cart is confirmed, so no stage waits for a round trip
 * of its own.
 */
public abstract class CartModule extends Module {
    private enum Stage {
        IDLE,
        PREPARE,
        DRAW,
        WAIT_SETUP,
        /** The bolt is queued for this tick's rotation callback, which ends the run. */
        SHOOTING,
        /** The shield waits for the tick after the shot, when the arrow has left the cells next to us. */
        SHIELD,
        /** A late shield is down; the blast gets a few ticks and then the cart says whether it went with it. */
        SHIELD_CHECK
    }

    /** Why a shield attempt left no block behind. */
    private enum ShieldProblem {
        NONE,
        NO_BLOCK,
        NO_CELL,
        NOT_PLACED,
        NOT_ACCEPTED
    }

    /** What one shield attempt did, or the step that stopped it. */
    private record ShieldAttempt(ShieldProblem problem, BlockPos cell, int rays, int of, int ticks) {
        static ShieldAttempt placed(BlockPos cell, int rays, int of, int ticks) {
            return new ShieldAttempt(ShieldProblem.NONE, cell, rays, of, ticks);
        }

        static ShieldAttempt failed(ShieldProblem problem, int ticks) {
            return new ShieldAttempt(problem, null, 0, 0, ticks);
        }
    }

    /**
     * A shield placement waiting for the tick after the shot, when the arrow has left the cells next to us.
     * The origin is the one the shot was solved from, so the retry checks the arrow's real remaining path.
     */
    private record ShieldRequest(CartSpot target, CartAim.Aim aim, Vec3 motion, double speed, Vec3 origin) {
    }

    private static final int ROTATION_PRIORITY = 100;

    // One tick past full charge: the server's use clock can be a tick behind ours, and a 19 tick draw is a
    // weaker shot that lands short of the cart.
    private static final int BOW_FULL_CHARGE = 21;

    private static final int INSTA_CONFIRM_LIMIT = 10;

    // Ticks after a late shield before the cart is checked: long enough for the arrow to land and the blast
    // to take the minecart with it.
    private static final int SHIELD_CHECK_TICKS = 4;

    /** Set once by the subclass constructor. */
    private boolean insta;
    private final int defaultKey;
    private final Setting<Keybind> actionBind;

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
        .description("Restores your selected hotbar slot after every item use. Stacks moved in from your inventory are always put back when the sequence ends.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> chatLog = sgGeneral.add(new BoolSetting.Builder()
        .name("chat-log")
        .description("Shows this module's messages in chat: placements, the reason a run stopped, the toggled line and the bind-clash warning. Turn it off to keep chat quiet; the module still runs.")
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
        .description("Enemy picks the best spot next to the closest player, and falls back to the block under your crosshair when nobody is near. Look always uses the block you aim at.")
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

    private final Setting<Boolean> shield = sgSafety.add(new BoolSetting.Builder()
        .name("shield")
        .description("Places a full block between you and the cart right after the arrow is fired, in the cell that cuts the most of the blast's sight rays to you. Uses a full block from your inventory that the selected shield list allows.")
        .defaultValue(false)
        .build()
    );

    private final Setting<ShieldMode> shieldMode = sgSafety.add(new EnumSetting.Builder<ShieldMode>()
        .name("shield-mode")
        .description("Which shield list decides the block: Whitelist places only a block on the whitelist, in list order; Blacklist places any full block that is not on the blacklist. Only the selected list applies.")
        .defaultValue(ShieldMode.Whitelist)
        .build()
    );

    private final Setting<List<Block>> shieldWhitelist = sgSafety.add(new BlockListSetting.Builder()
        .name("shield-whitelist")
        .description("Only these blocks may be used for the shield, tried in list order: the first one it can place wins. Empty means any full block. Used when shield-mode is Whitelist.")
        .defaultValue()
        .filter(this::canShield)
        .visible(() -> shieldMode.get() == ShieldMode.Whitelist)
        .build()
    );

    private final Setting<List<Block>> shieldBlacklist = sgSafety.add(new BlockListSetting.Builder()
        .name("shield-blacklist")
        .description("Blocks the shield never uses. Used when shield-mode is Blacklist.")
        .defaultValue()
        .filter(this::canShield)
        .visible(() -> shieldMode.get() == ShieldMode.Blacklist)
        .build()
    );

    private final Setting<Integer> confirmTimeout = sgAdvanced.add(new IntSetting.Builder()
        .name("confirm-timeout")
        .description("Ticks to wait for the server to confirm the cart before giving up.")
        .defaultValue(20)
        .range(1, 100)
        .sliderRange(5, 40)
        .build()
    );

    private Stage stage = Stage.IDLE;
    private CartSpot spot;
    private boolean holdingUseKey;
    private CartLoadout loadout;
    private String spotError = "No cart spot found.";
    private int ticks;
    private int cartAttempts;
    private boolean shieldWarned;
    private ShieldRequest pendingShield;
    private boolean lateShield;
    private Vec3 lastPos;
    private int bindClashTick = -100;

    protected CartModule(Category category, String name, String description, boolean insta, int defaultKey) {
        super(category, name, description);

        this.insta = insta;
        this.defaultKey = defaultKey;

        actionBind = sgGeneral.add(new KeybindSetting.Builder()
            .name("action-bind")
            .description("Runs one cart while the module is on, and does nothing while it is off. Keep it on a different key from the module's own Bind, which only switches the module on and off.")
            .defaultValue(Keybind.fromKey(defaultKey))
            .build()
        );
    }

    @Override
    public Module fromTag(CompoundTag tag) {
        super.fromTag(tag);

        // Before 1.2.0 the module bind was the key that ran the cart. It lives in "action-bind" now, so a
        // saved toggle bind on that key is dropped instead of toggling the module at the same time.
        if (keybind.isSet() && !keybind.hasMods() && keybind.getValue() == defaultKey) keybind.set(Keybind.none());

        // Before 1.6.0 both shield lists applied at once. Configs from then carry no marker, and a blacklist
        // with no whitelist meant "any full block except these" - the blacklist mode. Every other config
        // opens in the default whitelist mode, where an empty list means any full block.
        if (!tag.getBooleanOr("shield-mode-set", false)) {
            shieldMode.set(CartShield.savedMode(shieldWhitelist.get(), shieldBlacklist.get()));
        }

        return this;
    }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = super.toTag();

        // Marks the config as written after the shield lists became a choice, so the migration above does not
        // run again for a config whose mode is the default and therefore has nothing saved for it.
        if (tag != null) tag.putBoolean("shield-mode-set", true);

        return tag;
    }

    /**
     * The module's chat lines, behind the chat-log setting. Only the line is dropped: a run with chat-log off
     * still places carts, stops for the same reasons and stays armed the same way.
     */
    @Override
    public void info(String message, Object... args) {
        if (chatLog.get()) super.info(message, args);
    }

    @Override
    public void info(Component message) {
        if (chatLog.get()) super.info(message);
    }

    @Override
    public void warning(String message, Object... args) {
        if (chatLog.get()) super.warning(message, args);
    }

    @Override
    public void error(String message, Object... args) {
        if (chatLog.get()) super.error(message, args);
    }

    /** Meteor's own "Toggled" line, so chat-log off keeps the whole module quiet, not just its runs. */
    @Override
    public void sendToggledMsg() {
        if (chatLog.get()) super.sendToggledMsg();
    }

    @Override
    public void onDeactivate() {
        cleanup();
    }

    /** Called by {@link CartKeys} when a key is pressed. Only a module that is on runs a cart. */
    void onActionKey(KeyEvent input) {
        if (keybind.matches(input)) {
            if (actionBind.get().matches(input)) warnBindClash();
            return;
        }

        if (canRunAction() && actionBind.get().matches(input)) begin();
    }

    /** Called by {@link CartKeys} when a mouse button is pressed. */
    void onActionClick(MouseButtonInfo input) {
        if (keybind.matches(input)) {
            if (actionBind.get().matches(input)) warnBindClash();
            return;
        }

        if (canRunAction() && actionBind.get().matches(input)) begin();
    }

    /**
     * Says why a key that is both the module's Bind and the action bind never fires a cart. Meteor handles the
     * module Bind first and switches the module with it, so without this the key would look broken.
     */
    private void warnBindClash() {
        if (mc.player == null || mc.player.tickCount - bindClashTick < 40) return;

        bindClashTick = mc.player.tickCount;
        warning("The module Bind and action-bind are both " + actionBind.get()
            + ", so the key only switches the module on and off. Change one: the action bind fires carts while the module is on.");
    }

    /**
     * The action is armed only while the module is on, and a run is never restarted on top of itself. A key
     * that is also the module's own Bind is left to Meteor, which switches the module with it.
     */
    private boolean canRunAction() {
        return isActive() && stage == Stage.IDLE && mc.player != null && mc.gui.screen() == null;
    }

    /** Called by {@link CartKeys} every tick. */
    protected void tick() {
        if (!Utils.canUpdate() || mc.player == null || mc.level == null) {
            if (stage != Stage.IDLE) cleanup();
            return;
        }

        if (stage == Stage.IDLE) return;

        // Before this tick's movement: the difference to it is the movement the server puts on the arrow.
        lastPos = mc.player.position();

        switch (stage) {
            case PREPARE -> prepare();
            case DRAW -> draw();
            case WAIT_SETUP -> waitSetup();
            case SHOOTING -> waitShot();
            case SHIELD -> placePendingShield();
            case SHIELD_CHECK -> checkCart();
            default -> {
            }
        }
    }

    //region Sequence

    private void prepare() {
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

        if (!acquire()) {
            fail("Could not move the items you need into your hotbar.");
            return;
        }

        // The shield is an extra, not a cart requirement: without a block the cart still fires, and the
        // warning says why nothing will be placed. It comes after acquire(), so a run that fails early does
        // not carry a message about a block.
        if (shield.get() && findShield() == null) {
            warnShield("Shield is on but you have no block it may use, so no block will be placed.");
        }

        if (insta) warnIfNoFlame();

        ticks = 0;
        cartAttempts = 0;

        if (insta) {
            startDraw();
            return;
        }

        // Crossbow: the rail and the cart go down in this tick. The flame and the bolt follow together in
        // the tick the cart is confirmed - the flint packet is ordered before the crossbow packet, so the
        // arrow leaves into fire. No stage waits for a round trip of its own.
        if (!placeSetup(true)) return;

        stage = Stage.WAIT_SETUP;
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

        // The callback runs later in the tick, so the run's spot is captured rather than read from the field.
        CartSpot target = spot;
        CartAim.Aim aim = aimAt(target, CartAim.BOW_SPEED, shotMotion(false));

        Runnable action = () -> {
            // The module can be switched off between queueing this callback and its run late in the tick.
            if (loadout == null) return;

            // The queued rotation was solved from the previous tick's movement. A landing or a jump start
            // changes the movement the server puts on the arrow, so solve again here and send this one.
            Vec3 motion = releaseMotion();
            CartAim.Aim release = aimAt(target, CartAim.BOW_SPEED, motion);
            rotateNow(release);

            releaseBow();

            // Same tick as the release: the cart has to exist before the arrow's first movement tick. A block
            // that has to wait for that tick goes down on the next one; the run still has to confirm the cart.
            if (placeSetup(false)) {
                placeShield(target, release, motion, CartAim.BOW_SPEED);

                if (pendingShield != null) stage = Stage.SHIELD;
            }
        };

        if (rotate.get()) Rotations.rotate(aim.yaw(), aim.pitch(), ROTATION_PRIORITY, action);
        else action.run();

        ticks = 0;
        if (stage == Stage.DRAW) stage = Stage.WAIT_SETUP;
    }

    /**
     * Puts the rail and the cart down, both packets in this tick.
     *
     * <p>No rotation is queued here: Meteor runs one rotation callback per tick and the crossbow needs it
     * for the bolt, so a placement look is sent straight to the server and the player's own camera is left
     * alone. That also keeps the placement out of the tick's input, which reads the player's yaw.
     *
     * @param lookAtFace whether to send a look at the block the rail is clicked against
     */
    private boolean placeSetup(boolean lookAtFace) {
        if (!spotStillValid()) {
            fail("The cart spot is no longer valid.");
            return false;
        }

        FindItemResult rail = loadout.ensure(Items.RAIL);
        FindItemResult cart = loadout.ensure(Items.TNT_MINECART);

        if (!rail.found()) {
            fail("No rails left in your inventory.");
            return false;
        }

        if (!cart.found()) {
            fail("No TNT minecarts left in your inventory.");
            return false;
        }

        CartSpot target = spot;

        if (lookAtFace) {
            BlockPos support = target.supportPos();
            Vec3 hitVec = new Vec3(support.getX() + 0.5, support.getY() + 0.999, support.getZ() + 0.5);

            sendLook(Rotations.getYaw(hitVec), Rotations.getPitch(hitVec));
        }

        // Grass and flowers in the rail cell or the arrow's path are clicked away first, after the look so
        // the breaks go out with the view the server expects.
        CartClear.clear(mc.player.getEyePosition(), target.aimPoint(), target.railPos());

        if (!CartPlacer.placeRail(target, rail, swapBack.get())) {
            fail("Could not place the rail.");
            return false;
        }

        if (!CartPlacer.placeCart(target, cart, swapBack.get())) {
            fail("Could not place the cart.");
            return false;
        }

        if (swapBack.get()) InvUtils.swapBack();

        return true;
    }

    /**
     * Puts fire in the cell the shot crosses just before the cart, in the tick the bolt is fired.
     *
     * <p>The server applies the flint packet before the crossbow packet, so the flame is already lit for
     * the arrow's first flight tick; waiting for the fire's own confirmation was a second round trip for a
     * block that only has to exist a tick later.
     */
    private boolean lightFire(CartSpot target, CartAim.Aim aim, Vec3 motion) {
        // The flame goes on the path the shot will actually fly: the arrow drops below the straight line to
        // the cart, and at an angle that is a different cell from the one that line crosses.
        ArrowPath.FireSpot fireSpot = ArrowPath.fireSpot(target, arrowOrigin(), aim, CartAim.CROSSBOW_SPEED, motion);
        if (fireSpot == null) {
            fail("No room for fire in the arrow's path.");
            return false;
        }

        FindItemResult flint = loadout.ensure(Items.FLINT_AND_STEEL);
        if (!flint.found()) {
            fail("No flint and steel in your inventory.");
            return false;
        }

        sendLook(Rotations.getYaw(fireSpot.hitVec()), Rotations.getPitch(fireSpot.hitVec()));

        if (!CartPlacer.placeFire(fireSpot, flint, swapBack.get())) {
            fail("Could not light the fire.");
            return false;
        }

        if (swapBack.get()) InvUtils.swapBack();

        return true;
    }

    private void waitSetup() {
        BlockPos railPos = spot.railPos();
        boolean rail = isRail(railPos);
        boolean cart = hasCart(railPos);

        if (rail && cart) {
            // The arrow is already in the air for an insta cart. The crossbow fires in this tick, with the
            // flame going down just before the bolt, so the shot does not wait for a second round trip.
            if (!insta) {
                fireCrossbow();
                return;
            }

            // A block that went down after the arrow's first tick is the one thing that can stop the bolt:
            // give the blast its ticks and say whether the cart went with it.
            if (lateShield) {
                lateShield = false;
                ticks = 0;
                stage = Stage.SHIELD_CHECK;
                return;
            }

            stop();
            return;
        }

        // An insta cart cannot wait long, the arrow is already in the air.
        int limit = insta ? Math.min(confirmTimeout.get(), INSTA_CONFIRM_LIMIT) : confirmTimeout.get();
        if (ticks++ < limit) return;

        if (rail && !cart && cartAttempts == 0 && spotStillValid()) {
            cartAttempts++;
            ticks = 0;

            FindItemResult cartItem = loadout.ensure(Items.TNT_MINECART);

            if (cartItem.found() && CartPlacer.placeCart(spot, cartItem, swapBack.get())) {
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

    /** Fires the loaded crossbow at the cart, using the one rotation callback this tick has. */
    private void fireCrossbow() {
        FindItemResult crossbow = loadout.ensure(this::isLoadedCrossbow);
        if (!crossbow.found()) {
            fail("No loaded crossbow in your inventory.");
            return;
        }

        // The cart is still visible from the eyes. The spot search checked this a tick ago, but a block
        // that appeared since would stop the bolt, so it is checked again before the bolt is spent.
        if (!CartSpotFinder.hasLineOfSight(mc.player.getEyePosition(), spot)) {
            fail("The cart is no longer visible.");
            return;
        }

        // The shot runs in the rotation callback, later in this tick, so everything it needs is captured
        // here: the run is not cleaned up until after the crossbow is used.
        CartSpot target = spot;
        CartAim.Aim aim = aimAt(target, CartAim.CROSSBOW_SPEED, shotMotion(false));

        Runnable shot = () -> {
            // A switch-off after the callback was queued cancels the run and clears the loadout.
            if (loadout == null) return;

            // Same reason as the bow: the movement after the rotation can change on a landing or a jump.
            Vec3 motion = releaseMotion();
            CartAim.Aim fresh = aimAt(target, CartAim.CROSSBOW_SPEED, motion);

            // The flame goes down first, in this tick and solved from this tick's movement, so it is the
            // cell this exact shot crosses. Its packet is applied before the bolt, so the arrow leaves
            // into fire without the sequence waiting for the block to be confirmed.
            if (!lightFire(target, fresh, motion)) return;

            rotateNow(fresh);

            if (CartPlacer.useItem(crossbow, swapBack.get())) {
                if (swapBack.get()) InvUtils.swapBack();
            }

            // Sent right after the crossbow packet, so it is normally in place for the blast, and checked
            // against the arrow's path either way. When the arrow's own path leaves no cell free the block
            // goes down on the next tick instead, and the run ends with it there.
            placeShield(target, fresh, motion, CartAim.CROSSBOW_SPEED);

            if (pendingShield == null) stop();
            else stage = Stage.SHIELD;
        };

        // A run that somehow misses its callback must not fire again next tick. waitShot() cleans it up.
        ticks = 0;
        stage = Stage.SHOOTING;

        if (rotate.get()) Rotations.rotate(aim.yaw(), aim.pitch(), ROTATION_PRIORITY, shot);
        else shot.run();
    }

    /**
     * Places the shield that was waiting for the arrow's first tick, and gets the run moving again: the
     * crossbow's run is over with the block, while the bow's still has a cart to confirm.
     */
    private void placePendingShield() {
        ShieldRequest request = pendingShield;
        pendingShield = null;

        if (request == null) {
            // Not reachable: the stage is only entered with a request waiting.
        } else if (mc.isPaused()) {
            // A pause means the tick after the shot never came, and a block placed now would sit in front of an
            // arrow that has not moved yet, so the shield is dropped instead.
            warnShield("No shield block placed: the game was paused before the block could go down.");
        } else {
            ShieldAttempt attempt = attemptShield(request.origin(), request.target(), request.aim(),
                request.motion(), request.speed(), true);

            lateShield = attempt.problem() == ShieldProblem.NONE;
            reportShield(attempt, true);
        }

        if (insta) {
            stage = Stage.WAIT_SETUP;
        } else if (lateShield) {
            // The block went down after the arrow's first tick, so the blast is still a few ticks out.
            ticks = 0;
            stage = Stage.SHIELD_CHECK;
        } else {
            stop();
        }
    }

    /**
     * Waits out the blast after a block that went down late, then says whether the cart went with it. A bolt
     * that stopped on the block leaves the cart standing, which would otherwise end as a run that reported a
     * shield and no explosion.
     */
    private void checkCart() {
        if (ticks++ < SHIELD_CHECK_TICKS) return;

        if (hasCart(spot.railPos())) {
            warning("The cart is still standing, so the arrow probably stopped on the shield block.");
        }

        stop();
    }

    /**
     * The bolt runs in this tick's rotation callback, so by the next tick it has either fired or the
     * callback never ran - a camera that is not the player, for example. The run is finished here instead
     * of leaving its items swapped into the hotbar.
     */
    private void waitShot() {
        // A paused world sends no movement packet, so the callback cannot run until it is resumed.
        if (mc.isPaused()) return;

        if (ticks++ < 1) return;

        warning("The shot did not run, so no bolt was fired.");
        stop();
    }

    //endregion

    //region Setup

    private void startDraw() {
        FindItemResult bow = loadout.ensure(Items.BOW);
        if (!bow.found()) {
            fail("No bow in your inventory.");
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

    /** One thing the sequence needs, with the message to show when it is missing. */
    private record Requirement(String missing, Predicate<ItemStack> matches) {
    }

    /** Everything the sequence uses, so the presence check and the hotbar move cannot drift apart. */
    private List<Requirement> requirements() {
        List<Requirement> requirements = new ArrayList<>();

        requirements.add(new Requirement("No rails in your inventory.", stack -> stack.is(Items.RAIL)));
        requirements.add(new Requirement("No TNT minecarts in your inventory.", stack -> stack.is(Items.TNT_MINECART)));

        if (insta) {
            requirements.add(new Requirement("No bow in your inventory.", stack -> stack.is(Items.BOW)));
        } else {
            requirements.add(new Requirement("No loaded crossbow in your inventory.", this::isLoadedCrossbow));
            requirements.add(new Requirement("No flint and steel in your inventory.", stack -> stack.is(Items.FLINT_AND_STEEL)));
        }

        return requirements;
    }

    private String loadoutProblem() {
        for (Requirement requirement : requirements()) {
            if (!InvUtils.find(requirement.matches()).found()) return requirement.missing();
        }

        if (insta && !hasArrows()) return "No arrows left to shoot.";

        return null;
    }

    /** Puts one stack of everything the sequence uses into the hotbar, wherever it was in the inventory. */
    private boolean acquire() {
        for (Requirement requirement : requirements()) {
            if (!loadout.ensure(requirement.matches()).found()) return false;
        }

        return true;
    }

    private void warnIfNoFlame() {
        FindItemResult bow = loadout.ensure(Items.BOW);
        if (!bow.found()) return;

        ItemStack bowStack = mc.player.getInventory().getItem(bow.slot());
        if (Utils.getEnchantmentLevel(bowStack, Enchantments.FLAME) == 0) {
            warning("Your bow has no Flame enchantment, so the cart will not ignite.");
        }
    }

    private CartSpot findSpot() {
        if (targetMode.get() == TargetMode.Enemy) {
            Player target = TargetUtils.getPlayerTarget(enemyRange.get(), SortPriority.LowestDistance);

            if (target != null) {
                CartSpot found = CartSpotFinder.nearEntity(target, cartDistance.get(), placeReach(), selfDistance.get(), insta ? CartAim.BOW_SPEED : CartAim.CROSSBOW_SPEED);
                if (found == null) spotError = "No placeable spot next to " + target.getName().getString() + ".";
                return found;
            }

            // Nobody to cart: the block under the crosshair is used instead of failing.
        }

        CartSpot found = CartSpotFinder.fromCrosshair(placeReach(), selfDistance.get());
        if (found == null) {
            spotError = "Look at a solid block within reach with room for a rail and a cart.";
        }

        return found;
    }

    private boolean spotStillValid() {
        return spot != null && CartSpotFinder.isValid(spot.railPos(), placeReach(), selfDistance.get());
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

    /** One shield message per run, so a block lost after the first warning does not say it twice. */
    private void warnShield(String message) {
        if (shieldWarned) return;

        shieldWarned = true;
        warning(message);
    }

    /** Ends the run. The module stays on, so the action bind is ready for the next cart. */
    private void stop() {
        cleanup();
    }

    /** Called by {@link CartKeys} when the world is left, so nothing stays released or swapped. */
    void cancel() {
        cleanup();
    }

    /** Starts one cart from the action bind. */
    private void begin() {
        cleanup();

        stage = Stage.PREPARE;
        ticks = 0;
        cartAttempts = 0;
        loadout = new CartLoadout();
    }

    /** Puts everything back, whether the run finished, failed or was cancelled. */
    private void cleanup() {
        // A shield still waiting for its tick would otherwise vanish without a word, which is the one thing
        // the reporting is here to stop.
        if (pendingShield != null && Utils.canUpdate()) {
            warnShield("No shield block placed: the run ended before the block could go down.");
        }

        stage = Stage.IDLE;
        spot = null;
        shieldWarned = false;
        pendingShield = null;
        lateShield = false;

        // The bow is only released by vanilla while the use key is held, so a cancelled draw has to be
        // released here or the player stays slowed with the item in use.
        if (holdingUseKey) {
            holdingUseKey = false;
            mc.options.keyUse.setDown(false);

            if (mc.player != null && mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
        }

        if (mc.player != null) {
            if (InvUtils.previousSlot != -1) InvUtils.swapBack();
        } else {
            // Leaving a world with a swap still pending would make the next run restore a stale slot.
            InvUtils.previousSlot = -1;
        }

        if (loadout != null) {
            loadout.restore();
            loadout = null;
        }
    }

    /**
     * Sends a look direction to the server now, without turning the player: the camera rotation is only
     * safe after the tick's own input has run, and the placements go out at the head of the tick. The
     * packet is what the click is validated with, so the camera does not have to move.
     */
    private void sendLook(double yawDeg, double pitchDeg) {
        if (!rotate.get()) return;

        mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(
            (float) yawDeg, (float) pitchDeg, mc.player.onGround(), mc.player.horizontalCollision
        ));
    }

    /**
     * Sends the solved look direction now, after this tick's movement packet. Meteor's rotation API sends
     * its rotation before the movement, so on a landing or a jump start the server would otherwise shoot
     * along an aim solved from the previous tick's movement.
     */
    private void rotateNow(CartAim.Aim aim) {
        rotateNow(aim.yaw(), aim.pitch());
    }

    /** Turns the player and sends the look, after this tick's movement packet. */
    private void rotateNow(double yawDeg, double pitchDeg) {
        if (!rotate.get()) return;

        mc.player.setYRot((float) yawDeg);
        mc.player.setXRot((float) pitchDeg);

        sendLook(yawDeg, pitchDeg);
    }

    /**
     * The movement the arrow inherits. A fresh read is the position change of this tick, which is what the
     * server sends on to the arrow; the client velocity differs on a landing, a jump or a step up.
     */
    private Vec3 shotMotion(boolean fresh) {
        Vec3 motion = fresh && lastPos != null
            ? mc.player.position().subtract(lastPos)
            : mc.player.getDeltaMovement();

        // Vanilla only passes downward movement on when the shooter is not standing on the ground.
        if (mc.player.onGround()) motion = new Vec3(motion.x, 0, motion.z);

        return motion;
    }

    /**
     * The movement to solve the release with: the tick's position delta once the movement packet is out,
     * the velocity before it. With {@code rotate} off the release runs before the movement.
     */
    private Vec3 releaseMotion() {
        return rotate.get() ? shotMotion(true) : shotMotion(false);
    }

    /** Solves the shot for the cart, taking the movement the arrow inherits from us into account. */
    private CartAim.Aim aimAt(CartSpot target, double speed, Vec3 motion) {
        return CartAim.solve(arrowOrigin(), target.cartBox(), speed, motion);
    }

    /**
     * Puts a block between us and the blast, and says what happened.
     *
     * <p>The first attempt is in the shot tick, which is the only chance for a cart the arrow reaches on its
     * first tick. The arrow normally crosses the cells next to us on that tick, though, so when no cell is
     * left free the block goes down on the next tick instead: the arrow is past those cells then, and a cart
     * further than one tick away still explodes after the block is in the world.
     */
    private void placeShield(CartSpot target, CartAim.Aim aim, Vec3 motion, double speed) {
        if (!shield.get() || loadout == null) return;

        // The flight is the shot's own: the retry reuses this origin, so a player who moved does not shift it.
        Vec3 origin = arrowOrigin();

        ShieldAttempt attempt = attemptShield(origin, target, aim, motion, speed, false);
        if (attempt.problem() == ShieldProblem.NONE) {
            reportShield(attempt, false);
            return;
        }

        // Only a blocked cell is worth a second try: a missing block or a refused placement stays that way.
        // A hit that is at least two ticks out leaves a tick after the arrow's first one to place the block,
        // which is still before the blast.
        if (attempt.problem() == ShieldProblem.NO_CELL && attempt.ticks() >= 2) {
            pendingShield = new ShieldRequest(target, aim, motion, speed, origin);
            return;
        }

        reportShield(attempt, false);
    }

    /**
     * One shield placement, or the step that stopped it.
     *
     * <p>With {@code afterArrow} the arrow has already flown its first tick, so only the rest of its path can
     * catch the block; the cells it crossed on that first tick are free again.
     */
    private ShieldAttempt attemptShield(Vec3 origin, CartSpot target, CartAim.Aim aim, Vec3 motion, double speed, boolean afterArrow) {
        FindItemResult blocks = findShield();
        if (blocks == null) return ShieldAttempt.failed(ShieldProblem.NO_BLOCK, 0);

        ItemStack stack = stackIn(blocks);
        if (!(stack.getItem() instanceof BlockItem item)) return ShieldAttempt.failed(ShieldProblem.NOT_PLACED, 0);

        List<Vec3> flight = CartAim.flightPath(origin, target.cartBox(), speed, motion, aim);
        int ticks = flight.size() - 1;

        if (afterArrow) {
            // A flight that ends on its first tick has one segment, and a single point would leave nothing to
            // check at all: the retry needs a flight that is still going after the tick that just passed.
            if (ticks < 2) return ShieldAttempt.failed(ShieldProblem.NO_CELL, ticks);
            flight = flight.subList(1, flight.size());
        }

        CartShield.Spot spotToFill = CartShield.find(target, flight, item.getBlock().defaultBlockState());
        if (spotToFill == null) return ShieldAttempt.failed(ShieldProblem.NO_CELL, ticks);

        // Look at the face being clicked, so the placement goes out with the view it belongs to.
        rotateNow(Rotations.getYaw(spotToFill.hitVec()), Rotations.getPitch(spotToFill.hitVec()));
        if (!CartPlacer.placeBlock(spotToFill, blocks, swapBack.get())) {
            return ShieldAttempt.failed(ShieldProblem.NOT_PLACED, ticks);
        }

        if (swapBack.get()) InvUtils.swapBack();

        // The click is only a request: a cell the game refused, an occupied cell or a support that changed
        // since the pick shows up here rather than as a shield that is not there.
        BlockPos cell = spotToFill.cell();
        if (!mc.level.getBlockState(cell).is(item.getBlock())) {
            return new ShieldAttempt(ShieldProblem.NOT_ACCEPTED, cell, 0, 0, ticks);
        }

        return ShieldAttempt.placed(cell, spotToFill.rays(), CartShield.sightRays(mc.player.getBoundingBox()), ticks);
    }

    /** Says what a shield attempt did, so a shield that is not there never fails silently. */
    private void reportShield(ShieldAttempt attempt, boolean afterArrow) {
        switch (attempt.problem()) {
            case NONE -> info(String.format(
                "Shield block placed at %s%s: it cuts %d of the %d sight rays from the blast, which usually takes the block with it.",
                attempt.cell().toShortString(), afterArrow ? " a tick behind the arrow" : "",
                attempt.rays(), attempt.of()
            ));
            case NO_BLOCK -> warnShield("No shield block placed: you have no block it may use.");
            case NO_CELL -> warnShield(afterArrow
                ? "No shield block placed: the arrow crosses every cell next to you that would shield you."
                : "No shield block placed: the cart is too close, so the arrow crosses every cell next to you that would shield you and hits before a block could go down behind it.");
            case NOT_PLACED -> warnShield("No shield block placed: the block could not be placed.");
            case NOT_ACCEPTED -> warnShield("No shield block placed: the game did not accept the block at "
                + attempt.cell().toShortString() + ".");
        }
    }

    /**
     * A block that may be used as the shield: a full cube, not live TNT, and allowed by the selected list.
     * Every full block has the same shape, so the cell pick does not depend on which one is chosen.
     */
    private boolean shieldBlock(Block block) {
        return CartShield.allowed(block, shieldMode.get(), shieldWhitelist.get(), shieldBlacklist.get()) && shieldShape(block);
    }

    /** A real block that is not live TNT: every shield block needs an item to be placed with. */
    private static boolean shieldItem(Block block) {
        return block != Blocks.TNT && block.asItem() != Items.AIR;
    }

    /** Whether the block is a full cube at the player's feet. Needs a loaded level. */
    private boolean shieldCube(Block block) {
        return block.defaultBlockState().isCollisionShapeFullBlock(mc.level, mc.player.blockPosition());
    }

    private boolean shieldShape(Block block) {
        return shieldItem(block) && mc.level != null && mc.player != null && shieldCube(block);
    }

    /**
     * The stack to place. In whitelist mode it is the first listed block it can place, and an empty whitelist
     * means the first allowed full block in your inventory; in blacklist mode it is the first full block in
     * your inventory that is not listed. Null when nothing may be used.
     */
    private FindItemResult findShield() {
        if (loadout == null) return null;

        List<Block> whitelist = shieldMode.get() == ShieldMode.Whitelist ? shieldWhitelist.get() : List.of();

        if (whitelist.isEmpty()) {
            FindItemResult any = loadout.ensure(stack -> stack.getItem() instanceof BlockItem item && shieldBlock(item.getBlock()));
            return any.found() ? any : null;
        }

        // Availability goes through the loadout, so a listed block that cannot reach a hotbar slot is skipped
        // instead of being chosen and then failing to place.
        Block block = CartShield.firstUsable(whitelist,
            candidate -> shieldShape(candidate) && loadout.ensure(stack -> stack.is(candidate.asItem())).found());
        if (block == null) return null;

        FindItemResult found = loadout.ensure(stack -> stack.is(block.asItem()));
        return found.found() ? found : null;
    }

    /**
     * What either block list may hold. The shape needs a loaded level, so without one only the item and TNT
     * checks are applied; that only happens with the game menu open, and the block is checked again before it
     * is placed.
     */
    private boolean canShield(Block block) {
        return shieldItem(block) && (mc.level == null || mc.player == null || shieldCube(block));
    }

    /** The stack a {@link FindItemResult} points at. */
    private ItemStack stackIn(FindItemResult item) {
        if (!item.found()) return ItemStack.EMPTY;

        return item.isOffhand() ? mc.player.getOffhandItem() : mc.player.getInventory().getItem(item.slot());
    }

    /**
     * The configured placement cap, but never less than what vanilla lets you place within: your block
     * reach plus the one block of slack the server gives an interaction. Meteor's Reach, or any other mod
     * that extends it, is already part of {@code blockInteractionRange}.
     */
    private double placeReach() {
        return Math.max(placeRange.get(), mc.player.blockInteractionRange() + 1.0);
    }

    //endregion
}
