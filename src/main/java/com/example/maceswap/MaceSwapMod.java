package com.example.maceswap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/**
 * Client-side only. When another player comes within TRIGGER_DISTANCE blocks,
 * the hotbar selection switches to the mace. It NEVER attacks - you do the hitting.
 * When nobody is within RELEASE_DISTANCE anymore, it switches back to the slot you were on.
 */
public class MaceSwapMod implements ClientModInitializer {

    // ---- settings (change and rebuild) ----
    private static final double TRIGGER_DISTANCE = 6.0;  // swap to mace when a player is this close
    private static final double RELEASE_DISTANCE = 9.0;  // swap back when nobody is within this
    private static final boolean SWAP_BACK = true;       // go back to the previous slot
    // ---------------------------------------

    private int previousSlot = -1; // slot we were on before swapping, -1 = not swapped

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {
        LocalPlayer me = mc.player;
        if (me == null || mc.level == null || mc.screen != null) return; // in-game, no menu open
        if (me.isUsingItem()) return; // don't interrupt eating / bow / shield

        double nearest = nearestPlayerDistance(mc, me);
        Inventory inv = me.getInventory();

        if (nearest <= TRIGGER_DISTANCE) {
            int maceSlot = findMaceInHotbar(inv);
            if (maceSlot != -1 && inv.getSelectedSlot() != maceSlot) {
                if (previousSlot == -1) previousSlot = inv.getSelectedSlot();
                inv.setSelectedSlot(maceSlot);
            }
        } else if (nearest > RELEASE_DISTANCE && previousSlot != -1) {
            if (SWAP_BACK && inv.getItem(inv.getSelectedSlot()).is(Items.MACE)) {
                inv.setSelectedSlot(previousSlot);
            }
            previousSlot = -1;
        }
    }

    private static double nearestPlayerDistance(Minecraft mc, LocalPlayer me) {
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
