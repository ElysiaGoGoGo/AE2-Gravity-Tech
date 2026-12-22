package com.lumina.ae2_gvt.twinstar_machine.command;

import java.util.LinkedHashMap;
import java.util.Map;

import com.lumina.ae2_gvt.twinstar_machine.blockentity.PolarControllerBlockEntity;
import com.lumina.ae2_gvt.twinstar_machine.structure.TwinStarLayout;
import com.lumina.ae2_gvt.twinstar_machine.structure.TwinStarStructure;
import com.lumina.lmb.api.Multiblocks;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Developer tools. An explicit position always means the controller block. */
public final class TwinStarCommands {
    private TwinStarCommands() {}

    public static void register(RegisterCommandsEvent event) {
        var root = Commands.literal("twinstar").requires(s -> s.hasPermission(2));
        for (String action : new String[]{"build", "info", "preview"}) {
            root.then(Commands.literal(action)
                    .executes(c -> run(c.getSource(), action, null))
                    .then(Commands.argument("controller", BlockPosArgument.blockPos())
                            .executes(c -> run(c.getSource(), action, BlockPosArgument.getLoadedBlockPos(c, "controller")))));
        }
        event.getDispatcher().register(Commands.literal("gvt").requires(s -> s.hasPermission(2)).then(root));
    }

    private static int run(CommandSourceStack source, String action, BlockPos pos) {
        var level = source.getLevel();
        if (action.equals("build")) {
            Direction toward = Direction.fromYRot(source.getRotation().y);
            return build(source, pos != null ? pos : BlockPos.containing(source.getPosition()).relative(toward, 4),
                    toward.getOpposite());
        }
        if (pos == null) {
            double nearest = 32 * 32;
            var engine = Multiblocks.engine(level);
            if (engine != null) {
                for (var instance : engine.all()) {
                    if (!TwinStarStructure.ID.equals(instance.definition().id())) continue;
                    var anchor = BlockPos.of(instance.anchor());
                    double distance = anchor.distToCenterSqr(source.getPosition());
                    if (distance <= nearest && level.hasChunkAt(anchor)) {
                        nearest = distance;
                        pos = anchor;
                    }
                }
            }
        }
        if (pos == null || !(level.getBlockEntity(pos) instanceof PolarControllerBlockEntity be)) {
            source.sendFailure(Component.translatable("message.ae2_gvt.twinstar_machine.not_found"));
            return 0;
        }
        if (action.equals("preview")) {
            if (!be.formed()) {
                source.sendFailure(be.status(level));
                return 0;
            }
            be.preview(level);
            source.sendSuccess(() -> Component.translatable("message.ae2_gvt.twinstar_machine.preview"), false);
        } else {
            source.sendSuccess(() -> Component.literal(be.getBlockPos().toShortString() + "  ").append(be.status(level)), false);
        }
        return 1;
    }

    private static int build(CommandSourceStack source, BlockPos anchor, Direction front) {
        var level = source.getLevel();
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        for (int y = 0; y < 5; y++) {
            for (int z = 0; z < 5; z++) {
                for (int x = 0; x < 5; x++) {
                    char symbol = TwinStarLayout.cell(x, y, z);
                    if (symbol == '-') continue;
                    BlockPos pos = TwinStarStructure.position(anchor, front, x, y, z);
                    if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                            || !level.hasChunkAt(pos) || !level.isEmptyBlock(pos)) {
                        source.sendFailure(Component.translatable("message.ae2_gvt.twinstar_machine.obstructed",
                                pos.toShortString()));
                        return 0;
                    }
                    if (symbol != '.' && symbol != 'C') plan.put(pos, TwinStarStructure.part(x, y, z, front));
                }
            }
        }
        // Place the controller last so the engine sees the entire room at discovery.
        plan.put(anchor, TwinStarStructure.part(2, 0, 4, front));
        for (var entry : plan.entrySet()) {
            if (!level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL)) {
                source.sendFailure(Component.translatable("message.ae2_gvt.twinstar_machine.failed",
                        entry.getKey().toShortString()));
                return 0;
            }
        }
        source.sendSuccess(() -> Component.translatable("message.ae2_gvt.twinstar_machine.built",
                anchor.toShortString()), false);
        return 1;
    }
}
