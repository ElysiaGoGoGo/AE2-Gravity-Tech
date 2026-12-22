package com.lumina.ae2_gvt.twinstar_machine.client;

import appeng.api.stacks.GenericStack;
import appeng.client.gui.AESubScreen;
import appeng.client.gui.Icon;
import appeng.client.gui.NumberEntryType;
import appeng.client.gui.widgets.NumberEntryWidget;
import appeng.client.gui.widgets.TabButton;
import com.lumina.ae2_gvt.client.screen.AmountEntry;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.lumina.ae2_gvt.twinstar_machine.menu.PolarControllerMenu;

/**
 * How much of what is marked a slot of the polar controller is kept stocked with, as AE2's ME interface
 * asks it: middle-click a marked slot to get here. Positions: assets/ae2/screens/fusion_mark.json.
 */
public class PolarMarkScreen extends AESubScreen<PolarControllerMenu, PolarControllerScreen> {
    private final NumberEntryWidget amount;

    public PolarMarkScreen(PolarControllerScreen parent, int slot, GenericStack mark) {
        super(parent, "/screens/fusion_mark.json");
        widgets.add("back", new TabButton(Icon.BACK, TwinStarMachine.CONTROLLER.get().getName(), btn -> returnToParent()));
        amount = widgets.addNumberEntryWidget("amount", NumberEntryType.of(mark.what()));
        ((AmountEntry) amount).ae2_gvt$enableAmounts();
        amount.setTextFieldStyle(style.getWidget("amountInput"));
        amount.setMinValue(1);
        amount.setMaxValue(getMenu().markLimit(mark.what()));
        amount.setLongValue(mark.amount());
        amount.setOnChange(() -> amount.getLongValue().ifPresent(v -> getMenu().setMarkAmount(slot, v)));
        amount.setOnConfirm(this::returnToParent);
    }
}
