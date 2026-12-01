package com.example.maceswap;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3x2fStack;

public class MaceSwapMod implements ClientModInitializer {

    // ---- ORIGINAL SETTINGS (UNCHANGED) ----

    private static final double REACH = 6.0;
    private static final double FOV = 200.0;
    private static final double MIN_FALL_DISTANCE = 0.0;

    private static final long SWITCH_DELAY_MS = 30;
    private static final long RETURN_DELAY_MS = 120;

    private static final boolean SWITCH_BACK = true;
    private static final boolean AIR_ONLY = true;
    private static final boolean RETURN_ON_LAND = true;

    private static final boolean STUN_SLAM = true;
    private static final long STUN_SWAP_DELAY_MS = 30;

    // ---- TARGET SETTINGS (NEW) ----

    // لاعبين
    private static final boolean TARGET_PLAYERS = true;
    // موبات معادية (زومبي، سكيليتون، كريبر...)
    private static final boolean TARGET_HOSTILE_MOBS = true;
    // أي كائن حي تاني (حيوانات، فيلاجرز...) - لو true بيتجاهل اللي فوق
    private static final boolean TARGET_ALL_LIVING = false;

    // ---------------------------------------

    private static KeyMapping toggleKey;

    private boolean enabled = true;

    private int previousSlot = -1;

    private long detectedAt = 0;
    private long returnAt = 0;
    private long stunAt = 0;

    private boolean locked = false;
    private boolean lastAttackDown = false;
    private boolean lastOnGround = true;

    private double peakY = Double.NaN;

    // Status lamp timer
    private long statusUntil = 0;

    // ================= INITIALIZATION =================

    @Override
    public void onInitializeClient() {

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("maceswap", "main")
        );

        toggleKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping(
                        "key.maceswap.toggle",
                        InputConstants.Type.KEYSYM,
                        InputConstants.KEY_PAGEDOWN,
                        category
                )
        );

        // Register HUD lamp
        HudElementRegistry.attachElementBefore(
                VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("maceswap", "status_lamp"),
                this::renderStatusLamp
        );

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    // ================= STATUS LAMP =================

    private void renderStatusLamp(
            GuiGraphicsExtractor graphics,
            DeltaTracker deltaTracker
    ) {

        // Hide after 1 second
        if (System.currentTimeMillis() >= statusUntil) {
            return;
        }

        // Fractional size
        float size = 0.6f;
        float margin = 8.0f;

        // Bottom-right position
        float x = graphics.guiWidth() - margin - size;
        float y = graphics.guiHeight() - margin - size;

        // Green = ON / Red = OFF
        int color = enabled ? 0xFF39E66D : 0xFFFF4545;

        Matrix3x2fStack matrices = graphics.pose();

        matrices.pushMatrix();

        matrices.translate(x, y);
        matrices.scale(size, size);

        // Draw one tiny pixel
        graphics.fill(
                0, 0,
                1, 1,
                color
        );

        matrices.popMatrix();
    }

    // ================= RESET =================

    private void resetState() {

        previousSlot = -1;
        detectedAt = 0;
        returnAt = 0;
        stunAt = 0;
        locked = false;
    }

    // ================= MAIN TICK =================

    private void onTick(Minecraft mc) {

        LocalPlayer me = mc.player;

        // Toggle with Page Down
        while (toggleKey.consumeClick()) {

            enabled = !enabled;

            resetState();

            // Show lamp for 1 second
            statusUntil = System.currentTimeMillis() + 1000;
        }

        if (me == null || mc.level == null) return;

        boolean attackDown = mc.options.keyAttack.isDown();

        boolean clicked = attackDown && !lastAttackDown;

        lastAttackDown = attackDown;

        if (!enabled) return;

        long now = System.currentTimeMillis();

        Inventory inv = me.getInventory();

        boolean onMace =
                inv.getItem(inv.getSelectedSlot()).is(Items.MACE);

        boolean onAxe =
                inv.getItem(inv.getSelectedSlot()).is(ItemTags.AXES);

        boolean ground = me.onGround();

        // ---- stun slam: holding an axe ----

        if (!onAxe) stunAt = 0;

        if (STUN_SLAM && onAxe) {

            if (clicked && stunAt == 0 && hasTargetInFront(mc, me)) {
                stunAt = now + STUN_SWAP_DELAY_MS;
            }

            if (stunAt != 0 && now >= stunAt) {

                stunAt = 0;

                int maceSlot = findMaceInHotbar(inv);

                if (maceSlot != -1) {

                    previousSlot = inv.getSelectedSlot();

                    inv.setSelectedSlot(maceSlot);

                    returnAt = 0;
                }
            }

            return;
        }

        if (previousSlot != -1 && !onMace) {

            previousSlot = -1;
            returnAt = 0;
        }

        // After a click with the mace: schedule the return

        if (SWITCH_BACK && previousSlot != -1
                && onMace && clicked && returnAt == 0) {

            returnAt = now + RETURN_DELAY_MS;
        }

        // Landed while holding the mace without hitting

        if (SWITCH_BACK && AIR_ONLY && RETURN_ON_LAND
                && previousSlot != -1 && onMace
                && ground && returnAt == 0) {

            returnAt = now + RETURN_DELAY_MS;
        }

        if (returnAt != 0 && now >= returnAt) {

            if (previousSlot != -1 && onMace) {

                inv.setSelectedSlot(previousSlot);

                locked = true;
            }

            previousSlot = -1;
            returnAt = 0;

            return;
        }

        if (me.isUsingItem()) return;

        // Fall tracking

        double y = me.getY();

        if (Double.isNaN(peakY) || ground || y > peakY) {
            peakY = y;
        }

        boolean fallOk = (peakY - y) >= MIN_FALL_DISTANCE;

        boolean airOk = !AIR_ONLY || !ground;

        if (ground != lastOnGround) {

            locked = false;
            lastOnGround = ground;
        }

        boolean targetInReach = hasTargetInFront(mc, me);

        if (!targetInReach || !fallOk) {
            locked = false;
        }

        if (targetInReach && fallOk && airOk && !locked) {

            if (detectedAt == 0) {
                detectedAt = now;
            }

            if (now - detectedAt >= SWITCH_DELAY_MS) {

                int maceSlot = findMaceInHotbar(inv);

                if (maceSlot != -1
                        && inv.getSelectedSlot() != maceSlot) {

                    if (previousSlot == -1) {
                        previousSlot = inv.getSelectedSlot();
                    }

                    inv.setSelectedSlot(maceSlot);
                }
            }

        } else {

            detectedAt = 0;

            if (previousSlot != -1
                    && nearestDistance(mc, me) > REACH + 1.0) {

                if (SWITCH_BACK && onMace) {
                    inv.setSelectedSlot(previousSlot);
                }

                previousSlot = -1;
                returnAt = 0;
            }
        }
    }

    // ================= TARGET DETECTION =================

    private static boolean isValidTarget(LocalPlayer me, Entity other) {

        if (other == me || other.isSpectator() || !other.isAlive()) {
            return false;
        }

        if (!(other instanceof LivingEntity)) return false;

        if (TARGET_ALL_LIVING) return true;

        if (TARGET_PLAYERS && other instanceof Player) return true;

        if (TARGET_HOSTILE_MOBS && other instanceof Enemy) return true;

        return false;
    }

    private static boolean hasTargetInFront(
            Minecraft mc,
            LocalPlayer me
    ) {

        Vec3 look = me.getLookAngle();

        double halfFov = FOV / 2.0;

        for (Entity other : mc.level.entitiesForRendering()) {

            if (!isValidTarget(me, other)) continue;

            if (me.distanceTo(other) > REACH) continue;

            Vec3 to = other.getEyePosition()
                    .subtract(me.getEyePosition());

            if (to.lengthSqr() < 1.0E-6) return true;

            double dot = Math.max(
                    -1.0,
                    Math.min(1.0, look.dot(to.normalize()))
            );

            if (Math.toDegrees(Math.acos(dot)) <= halfFov) {
                return true;
            }
        }

        return false;
    }

    // ================= NEAREST DISTANCE =================

    private static double nearestDistance(
            Minecraft mc,
            LocalPlayer me
    ) {

        double best = Double.MAX_VALUE;

        for (Entity other : mc.level.entitiesForRendering()) {

            if (!isValidTarget(me, other)) continue;

            best = Math.min(best, me.distanceTo(other));
        }

        return best;
    }

    // ================= MACE SLOT =================

    private static int findMaceInHotbar(Inventory inv) {

        for (int i = 0; i < 9; i++) {

            if (inv.getItem(i).is(Items.MACE)) {
                return i;
            }
        }

        return -1;
    }
}
