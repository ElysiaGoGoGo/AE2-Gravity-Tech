package com.lumina.ae2_gvt.twinstar_machine.structure;

import java.util.HashMap;
import java.util.Map;

import com.lumina.ae2_gvt.AE2GravityTech;
import com.lumina.ae2_gvt.blocks.Blocks;
import com.lumina.ae2_gvt.hole.GravityHole;
import com.lumina.ae2_gvt.hub.HexagramHub;
import com.lumina.ae2_gvt.hub.HubStructureBlocks;
import com.lumina.ae2_gvt.structure.FusionStructure;
import com.lumina.ae2_gvt.twinstar_machine.TwinStarMachine;
import com.lumina.ae2_gvt.twinstar_machine.block.ChamberCasingBlock;
import com.lumina.ae2_gvt.twinstar_machine.block.ChamberPanelBlock;
import com.lumina.lmb.api.BlockMatchers;
import com.lumina.lmb.api.FormedLooks;
import com.lumina.lmb.api.Multiblocks;
import com.lumina.lmb.api.RoleBlocks;
import com.lumina.lmb.core.Definition;
import com.lumina.lmb.core.Match;
import com.lumina.lmb.core.Role;
import com.lumina.lmb.core.RoleField;
import com.lumina.lmb.core.Shape;

import appeng.core.definitions.AEBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.DeferredBlock;

public final class TwinStarStructure {
    public static final String ID = AE2GravityTech.MODID + ":twinstar_machine";
    private static final Map<Character, DeferredBlock<? extends Block>> PARTS = Map.ofEntries(
            Map.entry('a', TwinStarMachine.GRAVITY), Map.entry('b', TwinStarMachine.ANTIGRAVITY),
            Map.entry('d', TwinStarMachine.DEFLECTOR), Map.entry('D', TwinStarMachine.ANTI_DEFLECTOR),
            Map.entry('R', TwinStarMachine.RING), Map.entry('g', TwinStarMachine.GLASS),
            Map.entry('o', TwinStarMachine.ARRAY), Map.entry('c', TwinStarMachine.COUPLER),
            Map.entry('K', TwinStarMachine.CAP), Map.entry('C', TwinStarMachine.CONTROLLER),
            Map.entry('h', GravityHole.BLACK_HOLE), Map.entry('w', GravityHole.WHITE_HOLE));

    private TwinStarStructure() {}

    public static void register() {
        Map<Character, Role<BlockState>> key = new HashMap<>();
        PARTS.forEach((symbol, block) -> {
            String name = block.getId().getPath();
            Role<BlockState> role = Role.of(name, s -> s.is(block.get()) ? Match.of(BlockMatchers.id(s)) : null);
            key.put(symbol, role);
            if (symbol == 'a' || symbol == 'b')
                FormedLooks.set(ID, name, s -> s.setValue(ChamberCasingBlock.FORMED, true));
            // The blocks are invisible. The native hole pass reads this projection to constrain its lens.
            if (symbol == 'h' || symbol == 'w') FormedLooks.hide(ID, name);
        });
        key.put('.', Role.of("inside", BlockMatchers.air()));
        Role<BlockState> port = Role.of("port", s -> s.is(HubStructureBlocks.PORT_BLOCK.get())
                || s.is(Blocks.ENERGY_PORT.get()) || s.is(skyStone()) ? Match.of(BlockMatchers.id(s)) : null);
        RoleBlocks.prefer(port, HubStructureBlocks.PORT_BLOCK);
        key.put('p', port);
        var field = RoleField.layers(key, 'C', TwinStarLayout.LAYERS);
        Multiblocks.register(Definition.builder(ID, Shape.fixed(field))
                .facing(new int[]{0, 0, 1}, s -> {
                    if (!s.hasProperty(ChamberPanelBlock.FACING)) return null;
                    Direction front = s.getValue(ChamberPanelBlock.FACING);
                    return new int[]{front.getStepX(), 0, front.getStepZ()};
                })
                .hatchKinds(HexagramHub.PORT_KIND, FusionStructure.ENERGY_PORT_KIND)
                .limit(HexagramHub.PORT_KIND, 1, 3)
                .build());
    }

    private static Block skyStone() {
        return AEBlocks.SMOOTH_SKY_STONE_BLOCK.block();
    }

    public static boolean containsHole(ServerLevel level, BlockPos pos) {
        for (var owner : Multiblocks.owners(level, pos))
            if (owner.isFormed() && ID.equals(owner.definition().id())) return true;
        return false;
    }

    public static BlockPos position(BlockPos controller, Direction front, int x, int y, int z) {
        return controller.above(y).relative(front, z - 4).relative(front.getCounterClockWise(), x - 2);
    }

    /** Shared by the test builder and the one-time alignment of hand-placed parts. */
    public static BlockState part(int x, int y, int z, Direction front) {
        char symbol = TwinStarLayout.cell(x, y, z);
        if (symbol == 'p') return (x == 2 ? HubStructureBlocks.PORT_BLOCK.get() : skyStone()).defaultBlockState();
        BlockState state = PARTS.get(symbol).get().defaultBlockState();
        if (state.getBlock() instanceof ChamberCasingBlock && (y == 0 || y == 4)) {
            BlockPos offset = position(BlockPos.ZERO, front, x, 0, z).relative(front, 2);
            return state.setValue(ChamberCasingBlock.TILE, TwinStarLayout.tile(offset.getX(), offset.getZ()));
        }
        if (state.getBlock() instanceof ChamberPanelBlock) {
            Direction out;
            if (symbol == 'C') out = front;
            else if (z == 0) out = front.getOpposite();
            else out = x == 0 ? front.getClockWise() : front.getCounterClockWise();
            return state.setValue(ChamberPanelBlock.FACING, out);
        }
        return state;
    }

    /** Orient panels once, never overwrite a substituted hatch or load a neighbouring chunk. */
    public static void align(ServerLevel level, BlockPos controller, Direction front) {
        for (int y = 0; y < 5; y++) {
            for (int z = 0; z < 5; z++) {
                for (int x = 0; x < 5; x++) {
                    if ("abdDRco".indexOf(TwinStarLayout.cell(x, y, z)) < 0) continue;
                    BlockPos pos = position(controller, front, x, y, z);
                    if (!level.hasChunkAt(pos)) continue;
                    BlockState current = level.getBlockState(pos);
                    BlockState aligned = part(x, y, z, front);
                    if (current.is(aligned.getBlock()) && current != aligned)
                        level.setBlock(pos, aligned, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
    }
}
