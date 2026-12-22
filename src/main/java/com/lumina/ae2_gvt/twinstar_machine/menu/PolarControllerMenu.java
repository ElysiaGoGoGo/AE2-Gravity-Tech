package com.lumina.ae2_gvt.twinstar_machine.menu;

import appeng.menu.SlotSemantic;
import appeng.menu.SlotSemantics;
import appeng.menu.guisync.GuiSync;
import appeng.menu.interfaces.IProgressProvider;
import appeng.menu.slot.AppEngSlot;
import appeng.menu.slot.FakeSlot;
import appeng.menu.slot.OutputSlot;
import com.lumina.ae2_gvt.config.Config;
import com.lumina.ae2_gvt.menus.OversizedSlotMenu;
import com.lumina.ae2_gvt.twinstar_machine.blockentity.PolarControllerBlockEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;

public class PolarControllerMenu extends OversizedSlotMenu implements IProgressProvider {
    /** AE2's toolbox: the cards of a carried Network Tool, put into the machine from here. */
    private final appeng.menu.ToolboxMenu toolbox;
    private static final SlotSemantic[] MARK_ROWS = rows("POLAR_MARK_ROW_"), INPUT_ROWS = rows("POLAR_INPUT_ROW_"),
            OUTPUT_ROWS = rows("POLAR_OUTPUT_ROW_");

    private static final String SET_MARK = "setMarkAmount";
    private static final String RETURN_INPUTS = "returnInputs";

    private final PolarControllerBlockEntity controller;

    @GuiSync(10) public long stored;
    @GuiSync(11) public long capacity;
    @GuiSync(12) public long spent;
    @GuiSync(13) public long demand;
    @GuiSync(14) public int orders;
    @GuiSync(15) public int parallel;
    @GuiSync(16) public int limit;
    @GuiSync(17) public int progress;
    @GuiSync(18) public int time = 1;
    @GuiSync(19) public PolarControllerBlockEntity.State state = PolarControllerBlockEntity.State.UNFORMED;
    @GuiSync(20) public boolean paused;
    @GuiSync(21) public boolean online;

    public PolarControllerMenu(MenuType<?> menuType, int id, Inventory playerInventory, PolarControllerBlockEntity controller) {
        super(menuType, id, playerInventory, controller);
        this.controller = controller;
        registerClientAction("resume", this::resume);
        registerClientAction(RETURN_INPUTS, this::returnInputs);
        registerClientAction(SET_MARK, MarkAmount.class, m -> setMarkAmount(m.slot, m.amount));
        setupUpgrades(controller.getUpgrades());
        var marks = controller.getMarks().createMenuWrapper();
        for (int i = 0; i < marks.size(); i++) {
            addSlot(new FakeSlot(marks, i), MARK_ROWS[i / 3]);
        }
        var inputs = controller.getInputs().createMenuWrapper();
        for (int i = 0; i < inputs.size(); i++) {
            addOversizedSlot(new AppEngSlot(inputs, i), INPUT_ROWS[i / 3], controller.getInputs(), i);
        }
        var outputs = controller.getOutputs().createMenuWrapper();
        for (int i = 0; i < outputs.size(); i++) {
            addOversizedSlot(new OutputSlot(outputs, i, null), OUTPUT_ROWS[i / 3], controller.getOutputs(), i);
        }
        toolbox = new appeng.menu.ToolboxMenu(this);
        createPlayerInventorySlots(playerInventory);
    }

    private static SlotSemantic[] rows(String prefix) {
        SlotSemantic[] rows = new SlotSemantic[4];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = SlotSemantics.register(prefix + i, false);
        }
        return rows;
    }

    @Override
    public int getCurrentProgress() {
        return progress;
    }

    @Override
    public int getMaxProgress() {
        return time;
    }

    /** How much a marked slot is kept at. */
    public long markLimit(appeng.api.stacks.AEKey key) {
        return controller.getInputs().getMaxAmount(key);
    }

    public void setMarkAmount(int slot, long amount) {
        if (isClientSide()) {
            MarkAmount m = new MarkAmount();
            m.slot = slot;
            m.amount = amount;
            sendClientAction(SET_MARK, m);
        } else {
            controller.setMarkAmount(slot, amount);
        }
    }

    public static final class MarkAmount {
        public int slot;
        public long amount;
    }

    /** The return button: the input slots' contents go back into the network. */
    public void returnInputs() {
        if (isClientSide())
            sendClientAction(RETURN_INPUTS);
        else
            controller.returnInputs();
    }

    public void resume() {
        if (isClientSide()) sendClientAction("resume");
        else controller.resume();
    }

    public appeng.menu.ToolboxMenu getToolbox() {
        return toolbox;
    }

    @Override
    public void broadcastChanges() {
        if (isServerSide()) {
            toolbox.tick();
            stored = controller.storedFe();
            capacity = controller.capacity();
            spent = controller.energyIn();
            demand = controller.demand();
            orders = controller.orders();
            parallel = controller.parallel();
            limit = Config.POLAR_PARALLEL.get();
            progress = controller.progress();
            time = controller.duration();
            state = controller.state();
            paused = controller.paused();
            online = controller.getMainNode().isActive() && controller.getMainNode().getGrid() != null;
        }
        super.broadcastChanges();
    }
}
