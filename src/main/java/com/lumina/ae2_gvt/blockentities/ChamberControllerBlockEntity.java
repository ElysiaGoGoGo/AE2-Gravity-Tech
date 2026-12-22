package com.lumina.ae2_gvt.blockentities;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.orientation.BlockOrientation;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.AEKeyTypes;
import appeng.api.stacks.GenericStack;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import appeng.helpers.externalstorage.GenericStackFluidStorage;
import appeng.helpers.externalstorage.GenericStackItemStorage;
import appeng.util.ConfigInventory;
import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.hub.HexagramHub;
import com.lumina.ae2_gvt.hub.HubPortBlockEntity;
import com.lumina.ae2_gvt.storage.BlackHoleCell;
import com.lumina.ae2_gvt.structure.FusionStructure;
import com.lumina.lmb.core.Instance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

/** Inventory and port lifecycle shared by chambers. Only the structure ports expose ME cables. */
public abstract class ChamberControllerBlockEntity extends AENetworkedBlockEntity implements IUpgradeableObject, ICraftingMachine {
    private static final long SLOT_UNITS = 1L << 40;
    protected final ConfigInventory inputs = ConfigInventory.storage(12).allowOverstacking(true)
            .changeListener(this::onInputsChanged).build();
    protected final ConfigInventory marks = ConfigInventory.configStacks(inputs.size()).allowOverstacking(true)
            .changeListener(this::saveChanges).build();
    protected final ConfigInventory outputs;
    protected final IActionSource source = IActionSource.ofMachine(this);
    private final IItemHandler pipes;
    private final IFluidHandler fluidPipes = new GenericStackFluidStorage(inputs);
    private final Map<BlockPos, IGridConnection> links = new HashMap<>();
    private final Set<EnergyPortBlockEntity> energyPorts = new HashSet<>();

    protected ChamberControllerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state, int outputSlots, long outputUnits) {
        super(type, pos, state);
        getMainNode().setVisualRepresentation(state.getBlock());
        outputs = ConfigInventory.storage(outputSlots).allowOverstacking(true).changeListener(this::saveChanges).build();
        pipes = new PipeHandler(new GenericStackItemStorage(inputs), new GenericStackItemStorage(outputs));
        for (AEKeyType key : AEKeyTypes.getAll()) {
            long unit = Math.max(1, key.getAmountPerUnit());
            long capacity = Math.min(SLOT_UNITS, Long.MAX_VALUE / unit) * unit;
            inputs.setCapacity(key, capacity);
            marks.setCapacity(key, capacity);
            outputs.setCapacity(key, Math.min(outputUnits, Long.MAX_VALUE / unit) * unit);
        }
    }

    @Override
    public Set<Direction> getGridConnectableSides(BlockOrientation orientation) {
        return Set.of();
    }

    protected void onInputsChanged() {
        saveChanges();
    }

    public abstract IEnergyStorage energyPort();
    public abstract long storedFe();
    public abstract long energyIn();
    public long outFe() { return 0; }
    public long energyOut() { return 0; }

    protected boolean hasEnergyPorts() {
        return !energyPorts.isEmpty();
    }

    protected void updatePorts(ServerLevel level, @Nullable Instance<BlockState> structure) {
        boolean formed = structure != null && structure.isFormed();
        linkPorts(level, formed ? structure.members(HexagramHub.PORT_KIND) : Set.of());
        Set<Long> members = formed ? structure.members(FusionStructure.ENERGY_PORT_KIND) : Set.of();
        energyPorts.removeIf(port -> {
            if (!port.isRemoved() && members.contains(port.getBlockPos().asLong())) return false;
            port.detach(this);
            return true;
        });
        for (long packed : members) {
            BlockPos pos = BlockPos.of(packed);
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof EnergyPortBlockEntity port && energyPorts.add(port))
                port.attach(this);
        }
    }

    /** A link to each port of the formed chamber, none otherwise; as the hub does it. */
    private void linkPorts(ServerLevel level, Set<Long> members) {
        Set<BlockPos> ports = new HashSet<>();
        for (long p : members)
            ports.add(BlockPos.of(p));
        for (Iterator<Map.Entry<BlockPos, IGridConnection>> it = links.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, IGridConnection> e = it.next();
            IGridConnection link = e.getValue();
            boolean alive = link.a().getConnections().contains(link);
            if (!ports.contains(e.getKey()) || !alive) {
                if (alive)
                    link.destroy();
                if (level.hasChunkAt(e.getKey()) && level.getBlockEntity(e.getKey()) instanceof HubPortBlockEntity port
                        && port.getController() == this)
                    port.setMachine(null, false);
                it.remove();
            }
        }
        IGridNode own = getMainNode().getNode();
        if (own == null)
            return;
        for (BlockPos p : ports) {
            if (links.containsKey(p) || !level.isLoaded(p) || !(level.getBlockEntity(p) instanceof HubPortBlockEntity port))
                continue;
            IGridNode other = port.getMainNode().getNode();
            if (other == null)
                continue;
            try {
                links.put(p, GridHelper.createConnection(own, other));
            } catch (RuntimeException e) {
                // already joined (a cable between the same nodes): nothing to add
                AE2GravityTech.LOGGER.debug("chamber controller at {}: no link to port {}: {}", worldPosition, p, e.getMessage());
            }
        }
        // one port speaks for the chamber to the hub: one chamber, one machine
        BlockPos speaker = links.keySet().stream().min(Comparator.comparingLong(BlockPos::asLong)).orElse(null);
        for (BlockPos p : links.keySet())
            if (level.hasChunkAt(p) && level.getBlockEntity(p) instanceof HubPortBlockEntity port)
                port.setMachine(this, p.equals(speaker));
    }

    private void disconnect() {
        if (level instanceof ServerLevel server && (!links.isEmpty() || !energyPorts.isEmpty()))
            updatePorts(server, null);
    }

    @Override
    public void onChunkUnloaded() {
        disconnect();
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        disconnect();
        super.setRemoved();
    }

    protected long intoNetwork(AEKey key, long amount, Actionable mode) {
        if (!getMainNode().isActive() || getMainNode().getGrid() == null)
            return 0;
        return getMainNode().getGrid().getStorageService().getInventory().insert(key, amount, mode, source);
    }

    protected long fromNetwork(AEKey key, long amount) {
        return fromNetwork(key, amount, Actionable.MODULATE);
    }

    protected long fromNetwork(AEKey key, long amount, Actionable mode) {
        if (!getMainNode().isActive() || getMainNode().getGrid() == null) return 0;
        return getMainNode().getGrid().getStorageService().getInventory().extract(key, amount, mode, source);
    }

    /** What the network had no room for goes in once it does. */
    protected void deliver() {
        for (int i = 0; i < outputs.size(); i++) {
            AEKey key = outputs.getKey(i);
            if (key == null)
                continue;
            long inserted = intoNetwork(key, outputs.getAmount(i), Actionable.MODULATE);
            if (inserted > 0)
                outputs.extract(i, key, inserted, Actionable.MODULATE);
        }
    }

    /** The marked slots: what isn't marked there, or is too much, goes back; what is short is fetched; as an ME interface does. */
    protected void stock() {
        if (!getMainNode().isActive() || getMainNode().getGrid() == null)
            return;
        var storage = getMainNode().getGrid().getStorageService().getInventory();
        for (int i = 0; i < marks.size(); i++) {
            GenericStack marked = marks.getStack(i);
            if (marked == null)
                continue;
            AEKey mark = marked.what();
            AEKey held = inputs.getKey(i);
            if (held != null && !held.equals(mark)) {
                long back = storage.insert(held, inputs.getAmount(i), Actionable.MODULATE, source);
                inputs.extract(i, held, back, Actionable.MODULATE);
                if (inputs.getKey(i) != null)
                    continue;
            }
            long missing = Math.min(marked.amount(), inputs.getMaxAmount(mark)) - inputs.getAmount(i);
            if (missing < 0) {
                long back = storage.insert(mark, -missing, Actionable.MODULATE, source);
                inputs.extract(i, mark, back, Actionable.MODULATE);
            } else if (missing > 0) {
                long got = storage.extract(mark, missing, Actionable.MODULATE, source);
                if (got > 0)
                    inputs.insert(i, mark, got, Actionable.MODULATE);
            }
        }
    }

    public ConfigInventory getMarks() {
        return marks;
    }

    /** How much of what is marked in {@code slot} it is kept at. */
    public void setMarkAmount(int slot, long amount) {
        GenericStack mark = slot >= 0 && slot < marks.size() ? marks.getStack(slot) : null;
        if (mark != null && amount > 0)
            marks.setStack(slot, new GenericStack(mark.what(), Math.min(amount, inputs.getMaxAmount(mark.what()))));
    }

    /** The return button: whatever the input slots hold goes back into the network, as far as it takes it. */
    public void returnInputs() {
        if (!getMainNode().isActive() || getMainNode().getGrid() == null)
            return;
        var storage = getMainNode().getGrid().getStorageService().getInventory();
        for (int i = 0; i < inputs.size(); i++) {
            AEKey key = inputs.getKey(i);
            if (key == null)
                continue;
            long back = storage.insert(key, inputs.getAmount(i), Actionable.MODULATE, IActionSource.ofMachine(this));
            if (back > 0)
                inputs.extract(i, key, back, Actionable.MODULATE);
        }
    }

    public ConfigInventory getInputs() {
        return inputs;
    }

    public ConfigInventory getOutputs() {
        return outputs;
    }

    /** What item pipes see, and the hub through a port: the input slots, then the outputs (take out only). */
    public IItemHandler getPipeHandler() {
        return pipes;
    }

    /** What fluid pipes see: the input slots. */
    public IFluidHandler getFluidHandler() {
        return fluidPipes;
    }

    protected void recoverRemaining(Map<AEKey, BigInteger> recovery) {}

    public void dropContents() {
        if (!(level instanceof ServerLevel server))
            return;
        for (ItemStack stack : getUpgrades())
            if (!stack.isEmpty())
                Block.popResource(server, worldPosition, stack.copy());
        getUpgrades().clear();

        // Bound loose drops across both inventories. Keep each oversized stack together.
        FusionDrops drops = new FusionDrops();
        Map<AEKey, BigInteger> recovery = new java.util.LinkedHashMap<>();
        for (ConfigInventory slots : new ConfigInventory[] {outputs, inputs}) {
            for (int i = 0; i < slots.size(); i++) {
                AEKey key = slots.getKey(i);
                long amount = slots.getAmount(i);
                if (key == null || amount <= 0)
                    continue;
                if (key instanceof AEItemKey item) {
                    int size = item.toStack().getMaxStackSize();
                    if (drops.reserve(amount, size)) {
                        while (amount > 0) {
                            int count = (int) Math.min(amount, size);
                            Block.popResource(server, worldPosition, item.toStack(count));
                            amount -= count;
                        }
                        continue;
                    }
                }
                recovery.merge(key, BigInteger.valueOf(amount), BigInteger::add);
            }
        }
        recoverRemaining(recovery);
        if (!recovery.isEmpty())
            Block.popResource(server, worldPosition, BlackHoleCell.recover(server.getServer(), recovery));
        inputs.clear();
        outputs.clear();
    }

    /** The inputs as they are, then the outputs, refusing anything put in, which is how the hub tells outputs. */
    private record PipeHandler(IItemHandler in, IItemHandler out) implements IItemHandler {
        @Override
        public int getSlots() {
            return in.getSlots() + out.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot < in.getSlots() ? in.getStackInSlot(slot) : out.getStackInSlot(slot - in.getSlots());
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return slot < in.getSlots() ? in.insertItem(slot, stack, simulate) : stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot < in.getSlots() ? ItemStack.EMPTY : out.extractItem(slot - in.getSlots(), amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot < in.getSlots() ? in.getSlotLimit(slot) : out.getSlotLimit(slot - in.getSlots());
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < in.getSlots() && in.isItemValid(slot, stack);
        }
    }
}
