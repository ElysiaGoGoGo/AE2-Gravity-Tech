package com.lumina.ae2_gvt.twinstar_machine.blockentity;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.UpgradeInventories;
import appeng.core.definitions.AEItems;
import com.lumina.ae2_gvt.blockentities.ChamberControllerBlockEntity;
import com.lumina.ae2_gvt.storage.FeEnergy;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarOrbit;
import com.lumina.ae2_gvt.twinstar_machine.block.PolarControllerBlock;
import com.lumina.ae2_gvt.twinstar_machine.structure.TwinStarStructure;
import com.lumina.lmb.api.Multiblocks;
import com.lumina.lmb.core.Problem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.energy.IEnergyStorage;

public final class PolarControllerBlockEntity extends ChamberControllerBlockEntity {
    public enum State { UNFORMED, IDLE, RUNNING, NO_POWER, BLOCKED, MISSING, PAUSED }
    public static final int MAX_SPEED_CARDS = 4;
    private final PolarProcessor work = new PolarProcessor(this);
    private final PolarBuffer buffer = new PolarBuffer(this);
    private final IUpgradeInventory upgrades = UpgradeInventories.forMachine(TwinStarMachine.CONTROLLER.get(),
            MAX_SPEED_CARDS, this::onInputsChanged);
    private State state = State.UNFORMED;
    private boolean connected;
    private static final int FORM = 1, PREVIEW = 2, STOP = 3;
    public static final int PULSE_TICKS = 24, PREVIEW_TICKS = 200;
    // Block events are live only. Neither chunk data nor initial sync restarts an animation.
    private long formedAt = -1, previewAt = -1, processingAt;
    private TwinStarOrbit orbit;

    public PolarControllerBlockEntity(BlockPos pos, BlockState state) {
        super(TwinStarMachine.CONTROLLER_ENTITY.get(), pos, state, 12, 16_384);
    }

    public Direction front() {
        return getBlockState().getValue(PolarControllerBlock.FACING);
    }

    public BlockPos center() {
        return worldPosition.relative(front(), -2).above(2);
    }

    public boolean formed() {
        return getBlockState().getValue(PolarControllerBlock.FORMED);
    }

    public void clientTick() {
        if (!formed()) {
            orbit = null;
            return;
        }
        long now = level.getGameTime();
        boolean preview = previewAt >= 0 && now >= previewAt && now - previewAt < PREVIEW_TICKS;
        orbit().tick(state == State.RUNNING || preview);
    }

    private TwinStarOrbit orbit() {
        if (orbit == null) {
            // Entering range of a machine already at speed should not replay its entire spin-up.
            long elapsed = state == State.RUNNING ? level.getGameTime() - processingAt : 0;
            orbit = new TwinStarOrbit(elapsed);
        }
        return orbit;
    }

    public TwinStarOrbit.Frame orbit(float partial) {
        return orbit().sample(partial);
    }

    public void serverTick(ServerLevel level) {
        var structure = Multiblocks.at(level, worldPosition);
        boolean active = structure != null && structure.isFormed();
        if (active != formed()) {
            if (active) TwinStarStructure.align(level, worldPosition, front());
            BlockState next = getBlockState().setValue(PolarControllerBlock.FORMED, active);
            level.setBlock(worldPosition, next, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            level.blockEvent(worldPosition, next.getBlock(), active ? FORM : STOP, 0);
        }
        if (active != connected || (active && (level.getGameTime() + worldPosition.asLong()) % 5 == 0)) {
            updatePorts(level, structure);
            connected = active;
        }
        buffer.spent = 0;
        if (!active) {
            buffer.rate = 0;
            setState(State.UNFORMED);
            return;
        }
        deliver();
        if (!work.paused()) stock();
        setState(work.tick(level, buffer, 1 + upgrades.getInstalledUpgrades(AEItems.SPEED_CARD)));
    }

    private void setState(State next) {
        if (state != next) {
            state = next;
            if (next == State.RUNNING) processingAt = level.getGameTime();
            markForUpdate();
        }
    }

    @Override protected void onInputsChanged() {
        work.inputsChanged();
        super.onInputsChanged();
    }

    @Override public IUpgradeInventory getUpgrades() { return upgrades; }
    @Override public IEnergyStorage energyPort() { return buffer; }
    @Override public long storedFe() { return buffer.stored; }
    @Override public long energyIn() { return buffer.spent; }
    public long capacity() { return Math.max(buffer.stored, buffer.capacity()); }
    public long demand() { return buffer.rate; }
    public int progress() { return work.progress(); }
    public int duration() { return work.duration(); }
    public int parallel() { return work.runs(); }
    public int orders() { return work.orderCount(); }
    public State state() { return state; }
    public boolean paused() { return work.paused(); }
    boolean hasInputPort() { return !isRemoved() && formed() && hasEnergyPorts(); }
    long extractFE(long amount, Actionable mode) { return fromNetwork(FeEnergy.key(), amount, mode); }
    long offer(AEKey key, long amount, Actionable mode) { return intoNetwork(key, amount, mode); }

    @Override public PatternContainerGroup getCraftingMachineInfo() {
        return new PatternContainerGroup(AEItemKey.of(TwinStarMachine.CONTROLLER.get()), getName(), List.of());
    }

    // Keep provider fallback disabled even when paused. A refused order must not turn into loose items.
    @Override public boolean acceptsPlans() { return true; }

    @Override public boolean pushPattern(IPatternDetails pattern, KeyCounter[] supplied, Direction direction) {
        return level instanceof ServerLevel server && !isRemoved() && work.push(server, pattern, supplied);
    }

    @Override public void returnInputs() {
        work.pauseAndClear();
        buffer.rate = 0;
        super.returnInputs();
    }

    public void resume() { work.resume(); }

    @Override protected void recoverRemaining(Map<AEKey, BigInteger> recovery) { work.recover(recovery); }

    @Override public void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("storedFe", buffer.stored);
        inputs.writeToChildTag(tag, "inputs", registries);
        outputs.writeToChildTag(tag, "outputs", registries);
        marks.writeToChildTag(tag, "marks", registries);
        upgrades.writeToNBT(tag, "upgrades", registries);
        work.save(tag, registries);
    }

    @Override public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        buffer.stored = Math.max(0, tag.getLong("storedFe"));
        inputs.readFromChildTag(tag, "inputs", registries);
        outputs.readFromChildTag(tag, "outputs", registries);
        marks.readFromChildTag(tag, "marks", registries);
        upgrades.readFromNBT(tag, "upgrades", registries);
        work.load(tag, registries);
    }

    @Override protected void writeToStream(RegistryFriendlyByteBuf data) {
        super.writeToStream(data);
        data.writeEnum(state);
        if (state == State.RUNNING) data.writeLong(processingAt);
    }

    @Override protected boolean readFromStream(RegistryFriendlyByteBuf data) {
        boolean changed = super.readFromStream(data);
        State previous = state;
        state = data.readEnum(State.class);
        if (state == State.RUNNING) processingAt = data.readLong();
        return changed || previous != state;
    }

    public Component status(ServerLevel level) {
        var structure = Multiblocks.at(level, worldPosition);
        if (structure == null) return Component.translatable("message.ae2_gvt.twinstar_machine.pending");
        if (structure.isFormed()) return Component.translatable("message.ae2_gvt.twinstar_machine.formed");
        var message = Component.translatable("message.ae2_gvt.twinstar_machine.pending");
        for (var issue : Multiblocks.engine(level).problems(structure, 3)) {
            if (issue.type() == Problem.Type.TOO_FEW) {
                message.append("\n").append(Component.translatable("message.ae2_gvt.twinstar_machine.port"));
            } else if (issue.type() == Problem.Type.NOT_LOADED) {
                message.append("\n").append(Component.translatable("argument.pos.unloaded"))
                        .append(" @ " + BlockPos.of(issue.pos()).toShortString());
            } else {
                var role = switch (issue.role()) {
                    case "inside" -> Component.translatable("block.minecraft.air");
                    case "port" -> Component.translatable("message.ae2_gvt.twinstar_machine.socket");
                    default -> Component.translatable("block.ae2_gvt." + issue.role());
                };
                message.append("\n").append(role).append(" @ " + BlockPos.of(issue.pos()).toShortString());
            }
        }
        return message;
    }

    public void preview(ServerLevel level) {
        level.blockEvent(worldPosition, getBlockState().getBlock(), PREVIEW, 0);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != FORM && id != PREVIEW && id != STOP) return super.triggerEvent(id, param);
        if (level != null && level.isClientSide()) {
            formedAt = id == FORM ? level.getGameTime() : -1;
            previewAt = id == PREVIEW ? level.getGameTime() : -1;
        }
        return true;
    }

    public float formationAge(double now) {
        return formedAt < 0 ? PULSE_TICKS : (float) (now - formedAt);
    }

    public float previewAge(double now) {
        if (state == State.RUNNING) return (float) (Math.max(0, now - processingAt) % PREVIEW_TICKS);
        return previewAt < 0 ? PREVIEW_TICKS : (float) (now - previewAt);
    }
}
