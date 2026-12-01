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
 * It NEVER attacks - you do the hitting.
 */
public class MaceSwapMod implements ClientModInitializer {

    // ---- settings (change and rebuild) ----
    private static final double REACH = 6.0;            // blocks
    private static final double FOV = 200.0;            // degrees, total field of view in front of you
    private static final double MIN_FALL_DISTANCE = 3.0; // only swap after falling this many blocks (0 = always)
    private static final long SWITCH_DELAY_MS = 30;     // wait before swapping
    private static final boolean SWITCH_BACK = true;    // return to your previous slot
    // ---------------------------------------

    private int previousSlot = -1;
    private long detectedAt = 0;
    private double peakY = Double.NaN;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {
        LocalPlayer me = mc.player;
        if (me == null || mc.level == null) return;
        if (me.isUsingItem()) return;

        // track how far we have fallen from the highest point since last touching the ground
        double y = me.getY();
        if (Double.isNaN(peakY) || me.onGround() || y > peakY) peakY = y;
        boolean fallOk = (peakY - y) >= MIN_FALL_DISTANCE;

        Inventory inv = me.getInventory();
        boolean targetInReach = hasTargetInFront(mc, me);
        long now = System.currentTimeMillis();

        if (targetInReach && fallOk) {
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
            if (previousSlot != -1 && nearestDistance(mc, me) > REACH + 1.0) {
                if (SWITCH_BACK && inv.getItem(inv.getSelectedSlot()).is(Items.MACE)) {
                    inv.setSelectedSlot(previousSlot);
                }
                previousSlot = -1;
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
