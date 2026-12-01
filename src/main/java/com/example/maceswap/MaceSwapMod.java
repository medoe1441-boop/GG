package com.example.maceswap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * MaceSwap + Auto Stun Slam
 *
 * Features:
 * - Detects players in front.
 * - Tracks falling distance.
 * - Automatically attacks with an axe to stun an active shield.
 * - Switches to mace and attacks immediately after the axe.
 * - Automatically restores the previous hotbar slot.
 */

public class MaceSwapMod implements ClientModInitializer {

    // =============== SETTINGS ===============

    private static final double SCAN_REACH = 6.0;
    private static final double ATTACK_REACH = 3.0;

    private static final double FOV = 60.0;

    private static final double MIN_FALL_DISTANCE = 3.0;

    private static final long SWITCH_DELAY_MS = 30;

    private static final boolean AUTO_STUN_SLAM = true;
    private static final boolean AUTO_ATTACK = true;
    private static final boolean SWITCH_BACK = true;

    // =========================================

    private long detectedAt = 0;

    private boolean locked = false;

    private double peakY = Double.NaN;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {

        LocalPlayer me = mc.player;

        if (me == null || mc.level == null || mc.gameMode == null) {
            return;
        }

        if (!me.isAlive()) {
            reset();
            return;
        }

        Inventory inv = me.getInventory();

        long now = System.currentTimeMillis();

        // Track highest position while jumping
        double y = me.getY();

        if (Double.isNaN(peakY) || me.onGround() || y > peakY) {
            peakY = y;
        }

        // Only activate while falling
        boolean falling = !me.onGround()
                && me.getDeltaMovement().y < 0.0;

        boolean fallOk = falling
                && (peakY - y) >= MIN_FALL_DISTANCE;

        // Reset after landing
        if (me.onGround()) {
            locked = false;
            detectedAt = 0;
        }

        if (!AUTO_ATTACK || !AUTO_STUN_SLAM) {
            return;
        }

        if (me.isUsingItem()) {
            return;
        }

        // Find the closest player in front
        Player target = findTarget(mc, me);

        if (target == null || !fallOk) {
            detectedAt = 0;
            return;
        }

        // Prevent repeated attacks during the same fall
        if (locked) {
            return;
        }

        // Wait before attacking
        if (detectedAt == 0) {
            detectedAt = now;
        }

        if (now - detectedAt < SWITCH_DELAY_MS) {
            return;
        }

        // Wait until target is within actual attack range
        if (me.distanceTo(target) > ATTACK_REACH) {
            return;
        }

        // Execute combo
        boolean success = executeStunSlam(mc, me, target);

        if (success) {
            locked = true;
        }

        detectedAt = 0;
    }

    // =============== STUN SLAM ===============

    private boolean executeStunSlam(
            Minecraft mc,
            LocalPlayer me,
            Player target
    ) {

        Inventory inv = me.getInventory();

        int originalSlot = inv.getSelectedSlot();

        int axeSlot = findAxeInHotbar(inv);
        int maceSlot = findMaceInHotbar(inv);

        if (maceSlot == -1) {
            return false;
        }

        // STEP 1: Stun the shield using the axe
        if (target.isBlocking() && axeSlot != -1) {

            selectSlot(mc, inv, axeSlot);

            mc.gameMode.attack(me, target);
            me.swing(InteractionHand.MAIN_HAND);
        }

        // STEP 2: Switch to mace immediately
        selectSlot(mc, inv, maceSlot);

        // STEP 3: Hit the target with the mace
        mc.gameMode.attack(me, target);
        me.swing(InteractionHand.MAIN_HAND);

        // STEP 4: Return to previous slot
        if (SWITCH_BACK) {
            selectSlot(mc, inv, originalSlot);
        }

        return true;
    }

    // =============== TARGET DETECTION ===============

    private static Player findTarget(
            Minecraft mc,
            LocalPlayer me
    ) {

        Vec3 look = me.getLookAngle();

        double halfFov = FOV / 2.0;

        Player bestTarget = null;

        double bestDistance = Double.MAX_VALUE;

        for (Player other : mc.level.players()) {

            if (other == me
                    || other.isSpectator()
                    || !other.isAlive()) {
                continue;
            }

            double distance = me.distanceTo(other);

            if (distance > SCAN_REACH) {
                continue;
            }

            if (!me.hasLineOfSight(other)) {
                continue;
            }

            Vec3 direction = other.getEyePosition()
                    .subtract(me.getEyePosition());

            if (direction.lengthSqr() < 1.0E-6) {
                continue;
            }

            double dot = Math.max(
                    -1.0,
                    Math.min(1.0, look.dot(direction.normalize()))
            );

            double angle = Math.toDegrees(Math.acos(dot));

            if (angle > halfFov) {
                continue;
            }

            if (distance < bestDistance) {
                bestDistance = distance;
                bestTarget = other;
            }
        }

        return bestTarget;
    }

    // =============== HOTBAR FUNCTIONS ===============

    private static int findMaceInHotbar(Inventory inv) {

        for (int i = 0; i < 9; i++) {

            if (inv.getItem(i).is(Items.MACE)) {
                return i;
            }
        }

        return -1;
    }

    private static int findAxeInHotbar(Inventory inv) {

        for (int i = 0; i < 9; i++) {

            if (inv.getItem(i).getItem() instanceof AxeItem) {
                return i;
            }
        }

        return -1;
    }

    // =============== SLOT SWITCHING ===============

    private static void selectSlot(
            Minecraft mc,
            Inventory inv,
            int slot
    ) {

        if (slot < 0 || slot > 8) {
            return;
        }

        if (inv.getSelectedSlot() == slot) {
            return;
        }

        inv.setSelectedSlot(slot);

        if (mc.getConnection() != null) {

            mc.getConnection().send(
                    new ServerboundSetCarriedItemPacket(slot)
            );
        }
    }

    // =============== RESET ===============

    private void reset() {

        detectedAt = 0;
        locked = false;
        peakY = Double.NaN;
    }
}
