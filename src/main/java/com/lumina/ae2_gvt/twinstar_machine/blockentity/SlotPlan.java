package com.lumina.ae2_gvt.twinstar_machine.blockentity;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.util.ConfigInventory;

/** Simulate a whole group on one snapshot so that two different keys cannot claim the same empty slot. */
final class SlotPlan {
    private final ConfigInventory inventory;
    private final GenericStack[] slots;

    SlotPlan(ConfigInventory inventory) {
        this.inventory = inventory;
        slots = new GenericStack[inventory.size()];
        for (int i = 0; i < slots.length; i++) slots[i] = inventory.getStack(i);
    }

    long add(AEKey key, long amount) {
        if (!inventory.isSupportedType(key.getType())) return amount;
        long limit = inventory.getMaxAmount(key);
        for (int pass = 0; pass < 2 && amount > 0; pass++) {
            for (int i = 0; i < slots.length && amount > 0; i++) {
                var stack = slots[i];
                if (pass == 0 ? stack == null || !key.equals(stack.what()) : stack != null) continue;
                long held = stack == null ? 0 : stack.amount();
                long count = Math.min(amount, Math.max(0, limit - held));
                if (count > 0) slots[i] = new GenericStack(key, held + count);
                amount -= count;
            }
        }
        return amount;
    }

    void apply() {
        for (int i = 0; i < slots.length; i++)
            if (inventory.getStack(i) != slots[i]) inventory.setStack(i, slots[i]);
    }
}
