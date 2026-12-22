package com.lumina.ae2_gvt.twinstar_machine.blockentity;

import appeng.api.config.Actionable;
import com.lumina.ae2_gvt.config.Config;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** Input-only FE. ME storage supplies any shortfall, independently of AE grid power. */
final class PolarBuffer implements IEnergyStorage {
    private final PolarControllerBlockEntity owner;
    long stored, rate, spent;

    PolarBuffer(PolarControllerBlockEntity owner) {
        this.owner = owner;
    }

    long capacity() {
        long limit = Config.POLAR_BUFFER.get();
        long second = rate > limit / 20 ? limit : rate * 20;
        return Math.min(limit, Math.max(1_000_000, second));
    }

    boolean canPay(long cost) {
        return stored >= cost || owner.extractFE(cost - stored, Actionable.SIMULATE) == cost - stored;
    }

    boolean pay(long cost) {
        if (stored < cost) {
            if (!canPay(cost)) return false;
            long fetched = owner.extractFE(cost - stored, Actionable.MODULATE);
            stored += fetched;
            if (fetched > 0) owner.saveChanges();
            if (stored < cost) return false;
        }
        stored -= cost;
        spent = cost;
        return true;
    }

    @Override public int receiveEnergy(int offered, boolean simulate) {
        if (offered <= 0 || !canReceive()) return 0;
        int received = (int) Math.min(offered, Math.max(0, capacity() - stored));
        if (!simulate && received != 0) {
            stored += received;
            owner.saveChanges();
        }
        return received;
    }

    @Override public boolean canReceive() { return owner.hasInputPort(); }
    @Override public boolean canExtract() { return false; }
    @Override public int extractEnergy(int amount, boolean simulate) { return 0; }
    @Override public int getEnergyStored() { return (int) Math.min(Integer.MAX_VALUE, stored); }
    @Override public int getMaxEnergyStored() { return (int) Math.min(Integer.MAX_VALUE, Math.max(stored, capacity())); }
}
