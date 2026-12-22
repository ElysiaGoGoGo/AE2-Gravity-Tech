package com.lumina.ae2_gvt.twinstar_machine.client;

import java.util.List;
import java.util.Locale;

import appeng.api.stacks.GenericStack;
import appeng.api.upgrades.Upgrades;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.Icon;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.widgets.IconButton;
import appeng.client.gui.widgets.ToolboxPanel;
import appeng.client.gui.widgets.UpgradesPanel;
import appeng.init.client.InitScreens;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.FakeSlot;
import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.lumina.ae2_gvt.twinstar_machine.menu.PolarControllerMenu;
import com.lumina.lmb.compat.RecipeNumbers;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = AE2GravityTech.MODID, value = Dist.CLIENT)
public final class PolarControllerScreen extends AEBaseScreen<PolarControllerMenu> {
    private static final int INK = 0xff413f54;

    @SubscribeEvent
    static void register(RegisterMenuScreensEvent event) {
        InitScreens.register(event, TwinStarMachine.MENU.get(), PolarControllerScreen::new, "/screens/polar_controller.json");
    }

    public PolarControllerScreen(PolarControllerMenu menu, Inventory inventory, Component title, ScreenStyle style) {
        super(menu, inventory, title, style);
        addToLeftToolbar(new IconButton(button -> menu.returnInputs()) {
            @Override protected Icon getIcon() { return Icon.ARROW_LEFT; }
            @Override public List<Component> getTooltipMessage() {
                return List.of(label("refund"), label("refund_hint").copy().withStyle(ChatFormatting.GRAY));
            }
        });
        addToLeftToolbar(new IconButton(button -> menu.resume()) {
            @Override protected Icon getIcon() { return Icon.ARROW_RIGHT; }
            @Override public List<Component> getTooltipMessage() { return List.of(label("resume")); }
        });
        if (menu.getToolbox().isPresent()) widgets.add("toolbox", new ToolboxPanel(style, menu.getToolbox().getName()));
        widgets.add("upgrades", new UpgradesPanel(menu.getSlots(SlotSemantics.UPGRADE),
                () -> Upgrades.getTooltipLinesForMachine(TwinStarMachine.CONTROLLER.get())));
    }

    private static Component label(String path, Object... values) {
        return Component.translatable("gui.ae2_gvt.polar." + path, values);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 2 && hoveredSlot instanceof FakeSlot slot && hoveredSlot.hasItem()) {
            var mark = GenericStack.fromItemStack(slot.getItem());
            if (mark != null) {
                switchToScreen(new PolarMarkScreen(this, slot.getSlotIndex(), mark));
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public void drawBG(GuiGraphics g, int x, int y, int mx, int my, float partial) {
        super.drawBG(g, x, y, mx, my, partial);
        var state = label("state." + menu.state.name().toLowerCase(Locale.ROOT));
        int color = switch (menu.state) {
            case RUNNING -> 0xff116342;
            case NO_POWER, BLOCKED, MISSING -> 0xff924313;
            default -> INK;
        };
        int statusX = 224 - Math.min(92, font.width(state));
        var title = getTitle().getString().isEmpty() ? TwinStarMachine.CONTROLLER.get().getName() : getTitle();
        RecipeNumbers.drawLine(g, title, x + 8, y + 6, statusX - 14, INK);
        RecipeNumbers.drawLine(g, state, x + statusX, y + 6, 92, color);
        int width = (int) (105 * (double) menu.stored / Math.max(1, menu.capacity));
        g.fill(x + 9, y + 28, x + 9 + width, y + 30, 0xff52c7f9);
        RecipeNumbers.drawLine(g, label("stored", RecipeNumbers.compact(menu.stored)), x + 11, y + 19, 100, 0xffb9e9ff);
        RecipeNumbers.drawLine(g, label("spent", RecipeNumbers.compact(menu.spent)), x + 121, y + 19, 100, 0xffffd387);
        RecipeNumbers.drawLine(g, label("config"), x + 8, y + 35, 53, INK);
        RecipeNumbers.drawLine(g, label("inputs"), x + 66, y + 35, 53, INK);
        RecipeNumbers.drawLine(g, label("outputs"), x + 172, y + 35, 53, INK);
        RecipeNumbers.drawLine(g, label("queue", menu.orders, menu.parallel, menu.limit), x + 96, y + 121, 129, INK);
        long percent = 100L * menu.progress / Math.max(1, menu.time);
        int length = (int) (percent * 12 / 100);
        g.fill(x + 144, y + 71, x + 147, y + 71 + length, 0xff52c7f9);
        g.fill(x + 144, y + 94 - length, x + 147, y + 94, 0xfff7ba56);
        g.fill(x + 143, y + 80, x + 148, y + 85, 0xffc398ff);
        String text = percent + "%";
        g.drawString(font, text, x + 145 - font.width(text) / 2, y + 35, INK, false);
    }

    @Override protected void renderTooltip(GuiGraphics g, int x, int y) {
        int mx = x - leftPos, my = y - topPos;
        if (my >= 17 && my < 32 && mx >= 7 && mx < 225) {
            drawTooltip(g, x, y, List.of(label("buffer", menu.stored, menu.capacity), label("demand", menu.demand),
                    label(menu.online ? "online" : "offline")));
        } else if (mx >= 123 && mx < 167 && my >= 35 && my < 119) {
            drawTooltip(g, x, y, List.of(label("progress", menu.progress, menu.time), label("queue", menu.orders, menu.parallel, menu.limit)));
        } else if (mx >= 7 && mx < 62 && my >= 34 && my < 46) {
            drawTooltip(g, x, y, List.of(label("config_hint")));
        } else super.renderTooltip(g, x, y);
    }
}
