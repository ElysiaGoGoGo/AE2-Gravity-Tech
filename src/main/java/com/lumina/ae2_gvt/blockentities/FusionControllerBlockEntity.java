package com.lumina.ae2_gvt.blockentities;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.UpgradeInventories;
import appeng.core.definitions.AEItems;
import appeng.util.inv.InternalInventoryHost;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.PowerUnit;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.AEKeyTypes;
import appeng.util.ConfigInventory;
import appeng.util.inv.AppEngInternalInventory;
import com.lumina.ae2_gvt.blocks.Blocks;
import com.lumina.ae2_gvt.config.Config;
import com.lumina.ae2_gvt.blocks.FusionController;
import com.lumina.ae2_gvt.recipes.FusionRecipe;
import com.lumina.ae2_gvt.recipes.RecipeAmounts;
import com.lumina.ae2_gvt.recipes.FusionPatternMatch;
import com.lumina.ae2_gvt.recipes.PatternMatch;
import com.lumina.ae2_gvt.recipes.Recipes;
import com.lumina.ae2_gvt.structure.FusionStructure;
import com.lumina.lmb.api.Multiblocks;
import com.lumina.lmb.core.Instance;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * The fusion controller: an ME device, reached only through structure ports in the chamber's walls (the
 * same port as the twin-star hub's: it links their nodes to its own while formed); a cable can't connect
 * to the controller itself. It takes its power from the network and what it makes goes straight into the network.
 * Its input slots hold anything AE2 can, as an ME interface's storage does: items, fluids, gravitons…
 * A pattern provider, pipe or fluid pipe against a port or the controller fills them, or a hand. And as
 * on an ME interface, each has a marked slot: mark something and how much, and the slot is kept at
 * exactly that from the network, so a reaction goes on for as long as the network has the materials.
 * <p>
 * Energy burnt heats the plasma, which loses heat in proportion to its temperature, so it settles where
 * the two balance. The player sets the cap on what is burnt per tick; reactions ({@link FusionRecipe})
 * have a minimum temperature and only run at or above it, and while one runs the chamber gives several
 * times the energy burnt back to the network.
 * <p>
 * The chamber ({@link FusionStructure}) is a structure of the multiblock lib; once a second the
 * controller asks whether it stands. {@link #chamber} is its low corner while formed (synced, so the
 * client draws the plasma at its centre).
 */
public class FusionControllerBlockEntity extends ChamberControllerBlockEntity implements InternalInventoryHost {
    /** Acceleration cards: each one more step of the reaction a tick. */
    public static final int MAX_SPEED_CARDS = 4;
    private final IUpgradeInventory upgrades = UpgradeInventories.forMachine(Blocks.FUSION_CONTROLLER.get(), MAX_SPEED_CARDS, this::saveChanges);
    /** Reactions in the run going on (set when it starts). */
    private long runs = 1;
    /** A cold, unpowered chamber. */
    public static final double AMBIENT = 1500;
    /** Equilibrium Kelvin per FE/t of input. */
    public static final double KELVIN_PER_FE = 0.0005;
    /** Long max FE/t: no cap in practice. A chamber settles at 1,500 K + 0.0005 K per FE/t - 1,000,000 K at about 2e9 FE/t, far past the hottest colour (80,000 K at ~157M FE/t). */
    public static final long MAX_CAP = Long.MAX_VALUE;
    /** FE held from the energy ports: a second of the cap, and never less than this. */
    private static final long MIN_FE_BUFFER = 1_000_000;
    private static final long FE_BUFFER_TICKS = 20;
    /** The temperature shown as the aim while no reaction is loaded: that of the coolest. */
    public static final int LOWEST_NEED = 15_000;
    /** Fraction of the gap to the equilibrium closed per tick (heating / cooling rate). */
    private static final double RATE = 0.01;

    /** Search ceiling. Each recipe checks its own input and output products for overflow. */
    private static final long MAX_RUNS = Long.MAX_VALUE >>> 24;
    /** What an output slot holds: items. */
    private static final long OUTPUT_SLOT_UNITS = 16_384;
    /** How often items move between the controller and the network, in ticks. */
    private static final int TRANSFER_INTERVAL = 1;
    /** How often the chamber is checked, in ticks. */
    private static final int CHECK_INTERVAL = 20;
    /** Chambers whose controller was just removed, so its frames can be reset (see unformOnRemoval). */
    private static final Map<GlobalPos, BlockPos> LAST_CHAMBER = new ConcurrentHashMap<>();

    private double temperature = AMBIENT;
    /**
     * Just loaded, the network is not up yet and gives no energy for a few seconds; the plasma does not cool in that time, or a
     * chamber at millions of kelvin would be near ambient again when the world is back (not saved).
     */
    private int loadGrace = 200;
    private long energyCap = 0;
    private @Nullable BlockPos chamber;

    private long burning, giving;
    /** FE come in through the energy ports, burnt before the network's power. */
    private long storedFe;
    /** What a reaction gives back, kept for the energy ports to be drawn from; what does not fit goes to the network. */
    private long outFe;
    private final IEnergyStorage feInput = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int amount, boolean simulate) {
            int taken = (int) Math.min(Math.max(amount, 0), Math.max(0, feCapacity() - storedFe));
            if (!simulate && taken > 0) {
                storedFe += taken;
                setChanged();
            }
            return taken;
        }

        /** Cables and pipes draw the energy the reactions gave back (not what was put in). */
        @Override
        public int extractEnergy(int amount, boolean simulate) {
            int taken = (int) Math.min(Math.max(amount, 0), outFe);
            if (!simulate && taken > 0) {
                outFe -= taken;
                setChanged();
            }
            return taken;
        }

        /** What can be drawn: the energy given back. */
        @Override
        public int getEnergyStored() {
            return (int) Math.min(outFe, Integer.MAX_VALUE);
        }

        @Override
        public int getMaxEnergyStored() {
            return (int) Math.min(outCapacity(), Integer.MAX_VALUE);
        }

        @Override
        public boolean canExtract() {
            return true;
        }

        @Override
        public boolean canReceive() {
            return true;
        }
    };
    private @Nullable RecipeHolder<FusionRecipe> reaction;
    /** What pattern providers ordered and is still to do, first come first. */
    private final List<Order> orders = new ArrayList<>();
    private int progress;
    /** the reaction half done when the controller was saved, to be taken up again with its progress */
    private @Nullable ResourceLocation resume;
    private boolean recheck = true;
    /** Test only ({@code /gvt fusion free}): all the energy the cap lets it burn, for nothing; not saved. */
    private boolean free;

    public FusionControllerBlockEntity(BlockPos pos, BlockState state) {
        super(BlockEntities.FUSION_CONTROLLER.get(), pos, state, 20, OUTPUT_SLOT_UNITS);
    }

    @Override
    protected void onInputsChanged() {
        recheck = true;
        saveChanges();
    }

    public static void tick(Level level, BlockPos pos, BlockState state, FusionControllerBlockEntity be) {
        boolean check = (level.getGameTime() + pos.asLong()) % CHECK_INTERVAL == 0;
        if (!level.isClientSide() && check) {
            be.checkChamber((ServerLevel) level, pos, state);
            state = be.getBlockState();
        }
        boolean formed = state.getValue(FusionController.FORMED);
        if (!level.isClientSide()) {
            be.burn(formed);
            if (formed)
                be.react(level);
            be.giveBack();
            if (level.getGameTime() % TRANSFER_INTERVAL == 0) {
                be.deliver();
                be.stock();
            }
            if (check) {
                be.saveChanges();
                be.markForUpdate();     // what is really burnt: clients follow it
            }
        }
        double goal = formed ? AMBIENT + be.burning * KELVIN_PER_FE : AMBIENT;
        if (be.loadGrace > 0) {
            be.loadGrace--;
            if (goal < be.temperature)
                return;
        }
        be.temperature += (goal - be.temperature) * RATE;
        // the approach alone never arrives, and a target set to exactly what a reaction needs has to
        if (Math.abs(goal - be.temperature) < 1)
            be.temperature = goal;
    }

    /** What the energy ports can hold of what a reaction gave back: a second of it (at least a million), never above the config. */
    private long outCapacity() {
        long second = giving > Long.MAX_VALUE / FE_BUFFER_TICKS ? Long.MAX_VALUE : giving * FE_BUFFER_TICKS;
        return Math.min(Config.FUSION_OUTPUT_BUFFER.get(), Math.max(MIN_FE_BUFFER, second));
    }

    private long feCapacity() {
        long second = energyCap > MAX_CAP / FE_BUFFER_TICKS ? MAX_CAP : energyCap * FE_BUFFER_TICKS;
        return Math.max(MIN_FE_BUFFER, second);
    }

    @Override
    public IEnergyStorage energyPort() {
        return feInput;
    }

    /** Burns FE from the energy ports, then the FE in the network's storage, then the network's power, up to the cap. */
    private void burn(boolean formed) {
        burning = 0;
        if (!formed) {
            giving = 0;
        } else if (free) {
            burning = energyCap;
        } else {
            burning = Math.min(energyCap, storedFe);
            storedFe -= burning;
            // then the FE the network holds in its storage (disks): the network's power is spent last, since the disks are of no use without it
            if (burning < energyCap)
                burning += Math.max(0, fromNetwork(com.lumina.ae2_gvt.storage.FeEnergy.key(), energyCap - burning));
            if (burning < energyCap && getMainNode().isActive() && getMainNode().getGrid() != null) {
                double wanted = PowerUnit.FE.convertTo(PowerUnit.AE, energyCap - burning);
                double got = getMainNode().getGrid().getEnergyService().extractAEPower(wanted, Actionable.MODULATE, PowerMultiplier.CONFIG);
                burning = Math.min(energyCap, burning + (long) PowerUnit.AE.convertTo(PowerUnit.FE, got));
            }
        }
    }

    // ── pattern providers ──

    @Override
    public PatternContainerGroup getCraftingMachineInfo() {
        return new PatternContainerGroup(AEItemKey.of(Blocks.FUSION_CONTROLLER.get()), Blocks.FUSION_CONTROLLER.get().getName(),
                List.<Component>of());
    }

    /** Always: a provider told no here would put the items in as a pipe does. */
    @Override
    public boolean acceptsPlans() {
        return true;
    }

    /**
     * A pattern provider hands over the whole pattern, so the reaction is the one that makes what the pattern says, not a
     * guess from the slots; it runs as often as ordered and the leftovers of another reaction are not touched.
     */
    @Override
    public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputHolder, Direction ejectionDirection) {
        if (level == null || level.isClientSide())
            return false;
        dropEmptyOrders(level);
        Map<AEKey, Long> pushed = PatternMatch.sum(inputHolder);
        RecipeHolder<FusionRecipe> match = null;
        long ordered = 0;
        for (var holder : FusionPatternMatch.candidates(level, pattern.getOutputs())) {
            ordered = FusionPatternMatch.runs(holder.value(), pattern.getOutputs(), pushed);
            if (ordered > 0) {
                match = holder;
                break;
            }
        }
        if (match == null || !fits(pushed))
            return false;
        Order order = order(match.id());
        if (order == null)
            orders.add(order = new Order(match.id()));
        order.runs += ordered;
        for (var entry : pushed.entrySet())
            inputs.insert(entry.getKey(), entry.getValue(), Actionable.MODULATE, source);
        recheck = true;
        saveChanges();
        return true;
    }

    /** All of it fits into the input slots together. */
    private boolean fits(Map<AEKey, Long> pushed) {
        int empty = 0;      // the next empty slot not yet given away
        for (var entry : pushed.entrySet()) {
            AEKey key = entry.getKey();
            long left = entry.getValue(), room = inputs.getMaxAmount(key);
            for (int i = 0; i < inputs.size() && left > 0; i++)
                if (key.equals(inputs.getKey(i)))
                    left -= Math.max(0, room - inputs.getAmount(i));
            for (; left > 0 && empty < inputs.size(); empty++)
                if (inputs.getKey(empty) == null)
                    left -= room;
            if (left > 0)
                return false;
        }
        return true;
    }

    private @Nullable Order order(ResourceLocation id) {
        for (Order order : orders)
            if (order.recipe.equals(id))
                return order;
        return null;
    }

    /** Ends the orders that can't go on: the recipe is gone, or its materials were taken out. */
    private void dropEmptyOrders(Level level) {
        for (Iterator<Order> all = orders.iterator(); all.hasNext(); ) {
            Order order = all.next();
            var holder = order.holder(level);
            if (holder != null && holder.value().take(new FusionRecipe.Input(inputs), 1) != null)
                continue;
            all.remove();
            saveChanges();
        }
    }

    /** The ordered reaction to run: the one half done, else the first in the queue that can run now, else the first (it waits). */
    private @Nullable RecipeHolder<FusionRecipe> nextOrdered(Level level) {
        if (progress > 0 && reaction != null && order(reaction.id()) != null)
            return reaction;
        for (Order order : orders) {
            var holder = order.holder(level);
            if (holder != null && holder.value().take(new FusionRecipe.Input(inputs), 1) != null && resultsFit(holder.value(), 1))
                return holder;
        }
        return orders.getFirst().holder(level);
    }

    /** A recipe a pattern provider ordered, and the reactions of it still to do. */
    private static final class Order {
        final ResourceLocation recipe;
        long runs;
        private @Nullable RecipeHolder<FusionRecipe> holder;
        private @Nullable net.minecraft.world.item.crafting.RecipeManager from;

        Order(ResourceLocation recipe) {
            this.recipe = recipe;
        }

        @Nullable
        RecipeHolder<FusionRecipe> holder(Level level) {
            if (from != level.getRecipeManager()) {
                from = level.getRecipeManager();
                holder = null;
                for (var found : level.getRecipeManager().getAllRecipesFor(Recipes.FUSION.get()))
                    if (found.id().equals(recipe))
                        holder = found;
            }
            return holder;
        }
    }

    private void react(Level level) {
        if (recheck) {
            recheck = false;
            if (resume != null) {
                reaction = new Order(resume).holder(level);
                resume = null;
                if (reaction == null)
                    progress = 0;
            }
            dropEmptyOrders(level);
            FusionRecipe.Input input = new FusionRecipe.Input(inputs);
            if (!orders.isEmpty()) {
                // ordered reactions only: what else the slots could make waits until the orders are done
                RecipeHolder<FusionRecipe> next = nextOrdered(level);
                if (next != reaction) {
                    reaction = next;
                    progress = 0;
                }
            } else if (reaction == null || !reaction.value().matches(input, level)) {
                reaction = level.getRecipeManager().getAllRecipesFor(Recipes.FUSION.get()).stream()
                        .filter(r -> r.value().matches(input, level)).findFirst().orElse(null);
                progress = 0;
            }
        }
        giving = 0;
        if (reaction == null)
            return;
        FusionRecipe r = reaction.value();
        if (temperature < r.temperature())
            return;
        if (progress == 0)
            runs = Math.max(1, runsNow(r));
        // N reactions give N*F*(P-1)+F: the energy burnt (F) comes back once, each reaction adds its gain on top.
        // A recipe that gives nothing (P = 0) would go below zero here.
        giving = Math.max(0, (long) (burning * (runs * (r.power() - 1.0) + 1)));
        // one step a tick, one more for each acceleration card
        if (progress < r.time() - 1) {
            progress = Math.min(r.time() - 1, progress + 1 + upgrades.getInstalledUpgrades(AEItems.SPEED_CARD));
            return;
        }
        long n = Math.min(runs, runsNow(r));
        if (n <= 0)
            return;
        long[] taken = r.take(new FusionRecipe.Input(inputs), n);
        progress = 0;
        runs = 1;
        recheck = true;
        if (taken == null)
            return;
        for (int i = 0; i < taken.length; i++)
            if (taken[i] > 0)
                inputs.extract(i, inputs.getKey(i), taken[i], Actionable.MODULATE);
        for (ItemStack out : r.results()) {
            AEItemKey key = AEItemKey.of(out);
            long made = out.getCount() * n;
            // straight to the network, where a hub job waiting for it takes it first; the rest waits in the outputs
            long left = made - intoNetwork(key, made, Actionable.MODULATE);
            if (left > 0)
                outputs.insert(key, left, Actionable.MODULATE, source);
        }
        Order order = order(reaction.id());
        if (order != null) {
            order.runs -= n;
            if (order.runs <= 0) {
                orders.remove(order);
                reaction = null;
            }
        }
    }

    /** How many reactions can go together now: as many as the inputs cover and the network and the outputs take. */
    private long runsNow(FusionRecipe r) {
        FusionRecipe.Input input = new FusionRecipe.Input(inputs);
        // an order is not run past what was ordered
        Order order = order(reaction.id());
        long low = 0, high = order == null ? MAX_RUNS : Math.min(MAX_RUNS, order.runs);
        while (low < high) {
            long mid = low + (high - low + 1) / 2;
            if (r.take(input, mid) != null && resultsFit(r, mid))
                low = mid;
            else
                high = mid - 1;
        }
        return low;
    }

    /** The energy a reaction gives goes to the network's power first, then to the energy ports if the chamber has any, and what they cannot hold (all of it with no port) into the network's storage. */
    private void giveBack() {
        if (giving <= 0)
            return;
        long left = giving;
        // the network's power first, as far as it has room: a network that is full, or one that swallows without end (a creative
        // energy cell: its maximum is what it holds) takes nothing and the energy goes to the energy ports
        if (getMainNode().isActive() && getMainNode().getGrid() != null) {
            var energy = getMainNode().getGrid().getEnergyService();
            double room = energy.getMaxStoredPower() - energy.getStoredPower();
            if (room > 0) {
                double offered = Math.min(PowerUnit.FE.convertTo(PowerUnit.AE, left), room);
                double refused = energy.injectPower(offered, Actionable.MODULATE);
                left -= Math.min(left, (long) PowerUnit.AE.convertTo(PowerUnit.FE, offered - refused));
            }
        }
        if (left <= 0)
            return;
        // with an energy port, its buffer first, for the cables that draw it; what it cannot hold (and all of it with no port) goes into the
        // network's storage, as FE the network holds
        if (hasEnergyPorts()) {
            long kept = Math.min(left, Math.max(0, outCapacity() - outFe));
            outFe += kept;
            left -= kept;
        }
        if (left > 0)
            intoNetwork(com.lumina.ae2_gvt.storage.FeEnergy.key(), left, Actionable.MODULATE);
    }

    private boolean resultsFit(FusionRecipe r, long runs) {
        ConfigInventory test = ConfigInventory.storage(outputs.size()).allowOverstacking(true).build();
        for (AEKeyType type : AEKeyTypes.getAll())
            test.setCapacity(type, outputs.getCapacity(type));
        for (int i = 0; i < outputs.size(); i++)
            test.setStack(i, outputs.getStack(i));
        for (ItemStack out : r.results()) {
            AEItemKey key = AEItemKey.of(out);
            if (!RecipeAmounts.fits(out.getCount(), runs))
                return false;
            long left = out.getCount() * runs;
            // several results would each count the same free room of the network: only a single one relies on it
            if (r.results().size() == 1)
                left -= intoNetwork(key, left, Actionable.SIMULATE);
            if (left > 0 && test.insert(key, left, Actionable.MODULATE, source) != left)
                return false;
        }
        return true;
    }

    /** A result into the slots; false when it doesn't all fit. */
    private boolean add(ConfigInventory slots, ItemStack result) {
        return slots.insert(AEItemKey.of(result), result.getCount(), Actionable.MODULATE, source) == result.getCount();
    }

    @Override
    public IUpgradeInventory getUpgrades() {
        return upgrades;
    }

    @Override
    public void saveChangedInventory(AppEngInternalInventory inv) {
        saveChanges();
    }

    @Override
    public void onChangeInventory(AppEngInternalInventory inv, int slot) {
        recheck = true;
        saveChanges();
    }

    @Override
    public boolean isClientSide() {
        return level != null && level.isClientSide();
    }

    private void checkChamber(ServerLevel level, BlockPos pos, BlockState state) {
        Instance<BlockState> structure = Multiblocks.at(level, pos);
        boolean standing = structure != null && structure.isFormed();
        updatePorts(level, structure);
        BlockPos found = null;
        if (standing) {
            int[] bounds = structure.placement().bounds();
            found = new BlockPos(bounds[0], bounds[1], bounds[2]);
        }
        if (Objects.equals(found, chamber) && state.getValue(FusionController.FORMED) == (found != null)) {
            return;
        }
        if (chamber != null && !chamber.equals(found)) {
            FusionStructure.setFormed(level, chamber, false);
        }
        chamber = found;
        if (found != null) {
            FusionStructure.setFormed(level, found, true);
            LAST_CHAMBER.put(GlobalPos.of(level.dimension(), pos.immutable()), found);
        } else {
            LAST_CHAMBER.remove(GlobalPos.of(level.dimension(), pos));
        }
        level.setBlock(pos, state.setValue(FusionController.FORMED, found != null), Block.UPDATE_ALL);
        saveChanges();
        markForUpdate();
    }

    /** Called when the controller block is removed: the frames of its chamber go back to unformed. */
    public static void unformOnRemoval(Level level, BlockPos pos) {
        BlockPos chamber = LAST_CHAMBER.remove(GlobalPos.of(level.dimension(), pos));
        if (chamber != null) {
            FusionStructure.setFormed(level, chamber, false);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (chamber != null && level != null && !level.isClientSide()) {
            LAST_CHAMBER.put(GlobalPos.of(level.dimension(), worldPosition.immutable()), chamber);
        }
    }

    /** Low corner of the formed chamber, or null. */
    public @Nullable BlockPos chamber() {
        return chamber;
    }

    public double temperature() {
        return temperature;
    }

    public double equilibrium() {
        return AMBIENT + energyCap * KELVIN_PER_FE;
    }

    /** The controller nearest to {@code pos} within {@code reach} blocks, or null. */
    public static @Nullable FusionControllerBlockEntity nearest(Level level, BlockPos pos, int reach) {
        FusionControllerBlockEntity best = null;
        int chunks = (reach >> 4) + 1;
        for (int x = -chunks; x <= chunks; x++)
            for (int z = -chunks; z <= chunks; z++)
                for (BlockEntity be : level.getChunk((pos.getX() >> 4) + x, (pos.getZ() >> 4) + z).getBlockEntities().values())
                    if (be instanceof FusionControllerBlockEntity c && c.worldPosition.closerThan(pos, reach)
                            && (best == null || c.worldPosition.distSqr(pos) < best.worldPosition.distSqr(pos)))
                        best = c;
        return best;
    }

    /** Test only: turns free energy on or off; true when on. */
    public boolean toggleFree() {
        free = !free;
        return free;
    }

    /** Test only: how it is doing, in a line. */
    public Component describe() {
        Component doing = reaction == null ? Component.translatable("message.ae2_gvt.fusion.no_reaction")
                : temperature < reaction.value().temperature()
                ? Component.translatable("message.ae2_gvt.fusion.reaction_cold", reaction.id().toString(), progress, reaction.value().time(), reaction.value().temperature())
                : Component.translatable("message.ae2_gvt.fusion.reaction", reaction.id().toString(), progress, reaction.value().time());
        return Component.translatable("message.ae2_gvt.fusion.info",
                Component.translatable(formed() ? "message.ae2_gvt.fusion.formed" : "message.ae2_gvt.fusion.not_formed"),
                Component.translatable(getMainNode().isActive() ? "message.ae2_gvt.fusion.online" : "message.ae2_gvt.fusion.offline"),
                (long) temperature, energyCap, burning, giving, doing);
    }

    public int progress() {
        return progress;
    }

    /** How long the loaded reaction takes (1 with none). */
    public int reactionTime() {
        return reaction == null ? 1 : Math.max(1, reaction.value().time());
    }

    /** The temperature the loaded reaction needs. */
    public int need() {
        return reaction != null ? reaction.value().temperature() : LOWEST_NEED;
    }

    public long energyCap() {
        return energyCap;
    }

    public boolean formed() {
        return getBlockState().getValue(FusionController.FORMED);
    }

    /** FE waiting in the input buffer (from the energy ports). */
    @Override
    public long storedFe() {
        return storedFe;
    }

    /** FE a reaction gave back, waiting for cables to draw it. */
    @Override
    public long outFe() {
        return outFe;
    }

    /** Energy really burnt this tick. */
    @Override
    public long energyIn() {
        return burning;
    }

    /** Energy given back this tick, while a reaction runs. */
    @Override
    public long energyOut() {
        return giving;
    }

    public void setEnergyCap(long cap) {
        energyCap = Math.max(0, Math.min(MAX_CAP, cap));
        saveChanges();
        markForUpdate();
    }

    @Override
    public void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("temperature", temperature);
        tag.putLong("energyCap", energyCap);
        tag.putLong("storedFe", storedFe);
        tag.putLong("outFe", outFe);
        if (chamber != null) {
            tag.putLong("chamber", chamber.asLong());
        }
        inputs.writeToChildTag(tag, "inputs", registries);
        marks.writeToChildTag(tag, "marks", registries);
        outputs.writeToChildTag(tag, "output_stacks", registries);
        tag.putInt("progress", progress);
        ResourceLocation current = reaction != null ? reaction.id() : resume;
        if (current != null)
            tag.putString("current", current.toString());
        tag.putLong("runs", runs);
        ListTag queue = new ListTag();
        for (Order order : orders) {
            CompoundTag entry = new CompoundTag();
            entry.putString("recipe", order.recipe.toString());
            entry.putLong("runs", order.runs);
            queue.add(entry);
        }
        tag.put("orders", queue);
        upgrades.writeToNBT(tag, "upgrades", registries);
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        temperature = tag.contains("temperature") ? tag.getDouble("temperature") : AMBIENT;
        energyCap = tag.getLong("energyCap");
        storedFe = tag.getLong("storedFe");
        outFe = tag.getLong("outFe");
        chamber = tag.contains("chamber") ? BlockPos.of(tag.getLong("chamber")) : null;
        inputs.readFromChildTag(tag, "inputs", registries);
        marks.readFromChildTag(tag, "marks", registries);
        outputs.readFromChildTag(tag, "output_stacks", registries);
        // controllers saved with plain item slots
        if (tag.contains("outputs")) {
            AppEngInternalInventory old = new AppEngInternalInventory(outputs.size());
            old.readFromNBT(tag, "outputs", registries);
            for (ItemStack stack : old)
                if (!stack.isEmpty())
                    add(outputs, stack);
        }
        progress = tag.getInt("progress");
        resume = tag.contains("current") ? ResourceLocation.tryParse(tag.getString("current")) : null;
        reaction = null;
        runs = Math.max(1, tag.getLong("runs"));
        orders.clear();
        for (Tag entry : tag.getList("orders", Tag.TAG_COMPOUND)) {
            CompoundTag one = (CompoundTag) entry;
            ResourceLocation id = ResourceLocation.tryParse(one.getString("recipe"));
            if (id != null && one.getLong("runs") > 0) {
                Order order = new Order(id);
                order.runs = one.getLong("runs");
                orders.add(order);
            }
        }
        // controllers saved with chaos matter in a catalyst slot: it goes back with the outputs
        if (tag.contains("catalyst")) {
            AppEngInternalInventory old = new AppEngInternalInventory(1);
            old.readFromNBT(tag, "catalyst", registries);
            for (ItemStack stack : old)
                if (!stack.isEmpty())
                    add(outputs, stack);
        }
        upgrades.readFromNBT(tag, "upgrades", registries);
        recheck = true;
    }

    @Override
    protected void writeToStream(RegistryFriendlyByteBuf data) {
        super.writeToStream(data);
        data.writeDouble(temperature);
        data.writeLong(energyCap);
        data.writeLong(burning);
        data.writeLong(chamber == null ? Long.MIN_VALUE : chamber.asLong());
    }

    @Override
    protected boolean readFromStream(RegistryFriendlyByteBuf data) {
        boolean changed = super.readFromStream(data);
        temperature = data.readDouble();
        energyCap = data.readLong();
        burning = data.readLong();
        long low = data.readLong();
        chamber = low == Long.MIN_VALUE ? null : BlockPos.of(low);
        return changed;
    }

}
