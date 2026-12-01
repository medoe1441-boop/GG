package com.example.maceswap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side only. Switches the hotbar to the mace when a player is in reach.
 * It NEVER attacks - you do the hitting. After you click (hit or miss) it
 * returns to the slot you were on before.
 */
public class MaceSwapMod implements ClientModInitializer {

    // ---- settings (change and rebuild) ----
    private static final double REACH = 6.0;             // blocks
    private static final double FOV = 200.0;             // degrees
    private static final double MIN_FALL_DISTANCE = 0.0; // 0 = swap on the ground or in the air
    private static final long SWITCH_DELAY_MS = 30;      // wait before swapping to the mace
    private static final long RETURN_DELAY_MS = 120;     // wait after your click before swapping back
    private static final boolean SWITCH_BACK = true;
    // ---------------------------------------

    private int previousSlot = -1;
    private long detectedAt = 0;
    private long returnAt = 0;
    private boolean locked = false;        // no re-swap until the situation resets
    private boolean lastAttackDown = false;
    private boolean lastOnGround = true;
    private double peakY = Double.NaN;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {
        LocalPlayer me = mc.player;
        if (me == null || mc.level == null) return;

        long now = System.currentTimeMillis();
        Inventory inv = me.getInventory();

        // click detection (rising edge of the attack key)
        boolean attackDown = mc.options.keyAttack.isDown();
        boolean clicked = attackDown && !lastAttackDown;
        lastAttackDown = attackDown;

        boolean onMace = inv.getItem(inv.getSelectedSlot()).is(Items.MACE);

        // you changed the slot yourself -> forget the old plan
        if (previousSlot != -1 && !onMace) {
            previousSlot = -1;
            returnAt = 0;
        }

        // after a click with the mace: schedule the return
        if (SWITCH_BACK && previousSlot != -1 && onMace && clicked && returnAt == 0) {
            returnAt = now + RETURN_DELAY_MS;
        }
        if (returnAt != 0 && now >= returnAt) {
            if (previousSlot != -1 && onMace) {
                inv.setSelectedSlot(previousSlot);
                locked = true; // don't jump back to the mace while the same situation lasts
            }
            previousSlot = -1;
            returnAt = 0;
            return;
        }

        if (me.isUsingItem()) return;

        // fall tracking
        double y = me.getY();
        if (Double.isNaN(peakY) || me.onGround() || y > peakY) peakY = y;
        boolean fallOk = (peakY - y) >= MIN_FALL_DISTANCE;

        // jumping or landing resets the lock, so it can swap to the mace again
        boolean ground = me.onGround();
        if (ground != lastOnGround) {
            locked = false;
            lastOnGround = ground;
        }

        boolean targetInReach = hasTargetInFront(mc, me);
        if (!targetInReach || !fallOk) locked = false;

        if (targetInReach && fallOk && !locked) {
            if (detectedAt == 0) detectedAt = now;
            if (now - detectedAt >= SWITCH_DELAY_MS) {
                int maceSlot = findMaceInHotbar(inv);
                if (maceSlot != -1 && inv.getSelectedSlot() != maceSlot) {
                    if (previousSlot == -1) previousSlot = inv.getSelectedSlot();
                    inv.setSelectedSlot(maceSlot);
                }
            }
        } else {
            detectedAt = 0;
            // fallback: nobody around anymore -> go back
            if (previousSlot != -1 && nearestDistance(mc, me) > REACH + 1.0) {
                if (SWITCH_BACK && onMace) inv.setSelectedSlot(previousSlot);
                previousSlot = -1;
                returnAt = 0;
            }
        }
    }

    private static boolean hasTargetInFront(Minecraft mc, LocalPlayer me) {
        Vec3 look = me.getLookAngle();
        double halfFov = FOV / 2.0;
        for (Player other : mc.level.players()) {
            if (other == me || other.isSpectator() || !other.isAlive()) continue;
            if (me.distanceTo(other) > REACH) continue;
            Vec3 to = other.getEyePosition().subtract(me.getEyePosition());
            if (to.lengthSqr() < 1.0E-6) return true;
            double dot = Math.max(-1.0, Math.min(1.0, look.dot(to.normalize())));
            if (Math.toDegrees(Math.acos(dot)) <= halfFov) return true;
        }
        return false;
    }

    private static double nearestDistance(Minecraft mc, LocalPlayer me) {
        double best = Double.MAX_VALUE;
        for (Player other : mc.level.players()) {
            if (other == me || other.isSpectator() || !other.isAlive()) continue;
            best = Math.min(best, me.distanceTo(other));
        }
        return best;
    }

    private static int findMaceInHotbar(Inventory inv) {
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).is(Items.MACE)) return i;
        }
        return -1;
    }
}
