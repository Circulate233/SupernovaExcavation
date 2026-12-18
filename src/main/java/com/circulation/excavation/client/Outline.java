package com.circulation.excavation.client;

import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.world.Sections;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.context.ContextKey;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Optional;

final class Outline {
    private static final ContextKey<Lines[]> OUTLINE = new ContextKey<>(SupernovaExcavation.id("outline"));
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
        .withLocation(SupernovaExcavation.id("pipeline/outline")).withDepthStencilState(Optional.empty()).build();
    private static final RenderType TYPE = RenderType.create("nove_excavation_outline", RenderSetup.builder(PIPELINE).createRenderSetup());
    private Lines[] visible;
    private final Long2ObjectOpenHashMap<Mesh> meshes = new Long2ObjectOpenHashMap<>();
    private final ArrayDeque<Mesh> rebuild = new ArrayDeque<>();
    private Sections building, queued;

    void replace(Sections cells) {
        queued = cells;
    }

    boolean busy() {
        return building != null || queued != null;
    }

    private void prepare() {
        building = queued;
        queued = null;
        for (Mesh mesh : meshes.values()) mesh.live = false;
        building.forEach((key, bits) -> {
            Mesh mesh = meshes.get(key);
            if (mesh == null) {
                mesh = new Mesh(key);
                meshes.put(key, mesh);
            }
            mesh.live = true;
            if (!Arrays.equals(mesh.cells, bits)) {
                mesh.cells = bits;
                mesh.dirtyNeighbors(meshes);
            }
        });
        for (Mesh mesh : meshes.values()) if (!mesh.live) mesh.dirtyNeighbors(meshes);
        for (Mesh mesh : meshes.values()) {
            if (mesh.live && mesh.dirty) rebuild.addLast(mesh);
        }
    }

    private void update() {
        long deadline = System.nanoTime() + 1500000L;
        if (building == null) prepare();
        while (!rebuild.isEmpty()) {
            rebuild.getFirst().build(building);
            rebuild.removeFirst();
            if (!rebuild.isEmpty() && System.nanoTime() - deadline >= 0) return;
        }
        Iterator<Mesh> it = meshes.values().iterator();
        while (it.hasNext()) {
            Mesh mesh = it.next();
            if (!mesh.live) {
                it.remove();
            } else mesh.commit();
        }
        visible = meshes.values().stream().map(mesh -> mesh.lines).toArray(Lines[]::new);
        building = null;
    }

    void clear() {
        visible = null;
        meshes.clear();
        rebuild.clear();
        building = queued = null;
    }

    static void register(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(PIPELINE);
    }

    void extract(ExtractLevelRenderStateEvent event) {
        if (busy()) update();
        if (visible != null && visible.length > 0) event.getRenderState().setRenderData(OUTLINE, visible);
    }

    static void draw(SubmitCustomGeometryEvent event) {
        var state = event.getLevelRenderState();
        Lines[] lines = state.getRenderData(OUTLINE);
        if (lines == null) return;
        var camera = state.cameraRenderState.pos;
        event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), TYPE, (pose, buffer) -> {
            for (Lines mesh : lines) {
                float x = (float) (mesh.x - camera.x);
                float y = (float) (mesh.y - camera.y);
                float z = (float) (mesh.z - camera.z);
                for (int i = 0; i < mesh.vertices.length; i += 2) {
                    int a = mesh.vertices[i], b = mesh.vertices[i + 1];
                    int axis = b - a;
                    vertex(buffer, pose.pose(), x, y, z, a, axis);
                    vertex(buffer, pose.pose(), x, y, z, b, axis);
                }
            }
        });
    }

    private static void vertex(VertexConsumer buffer, Matrix4f pose, float x, float y, float z, int v, int axis) {
        buffer.addVertex(pose, x + (v & 31), y + (v >> 5 & 31), z + (v >> 10)).setColor(-1)
            .setNormal(axis == 1 ? 1 : 0, axis == 32 ? 1 : 0, axis == 1024 ? 1 : 0).setLineWidth(1.6F);
    }

    private record Lines(int x, int y, int z, int[] vertices) {}

    private static final class Mesh {
        final int x, y, z;
        long[] cells;
        boolean live, dirty;
        final IntArrayList staged = new IntArrayList();
        Lines lines;

        Mesh(long key) {
            BlockPos section = BlockPos.of(key);
            x = section.getX() << 4;
            y = section.getY() << 4;
            z = section.getZ() << 4;
        }

        void dirtyNeighbors(Long2ObjectOpenHashMap<Mesh> meshes) {
            for (int i = -16; i <= 16; i += 16)
                for (int j = -16; j <= 16; j += 16)
                    for (int k = -16; k <= 16; k += 16) {
                        if (i != 0 && j != 0 && k != 0) continue;
                        Mesh mesh = meshes.get(Sections.key(x + i, y + j, z + k));
                        if (mesh != null) mesh.dirty = true;
                    }
        }

        void commit() {
            if (!dirty) return;
            lines = new Lines(x, y, z, staged.toIntArray());
            dirty = false;
        }

        void build(Sections all) {
            staged.clear();
            for (int row = 0; row < 256; row++) {
                int set = rowBits(row);
                if (set == 0) continue;
                int b = row >> 4, c = row & 15;
                if (b > 0 && b < 15 && c > 0 && c < 15) {
                    int surrounded = set & rowBits(row - 1) & rowBits(row + 1)
                        & rowBits(row - 16) & rowBits(row + 16);
                    int interior = surrounded & (surrounded << 1) & (surrounded >>> 1)
                        & rowBits(row - 17) & rowBits(row - 15) & rowBits(row + 15) & rowBits(row + 17);
                    set &= ~interior;
                }
                for (; set != 0; set &= set - 1) {
                    int a = Integer.numberOfTrailingZeros(set);
                    for (int u = -1; u <= 1; u += 2) {
                        for (int v = -1; v <= 1; v += 2) {
                            edge(all, a, b, c, 0, u, v);
                            edge(all, a, b, c, u, 0, v);
                            edge(all, a, b, c, u, v, 0);
                        }
                    }
                }
            }
        }

        private int rowBits(int row) {
            return (int) (cells[row >>> 2] >>> (row << 4)) & 0xffff;
        }

        private boolean contains(Sections all, int a, int b, int c) {
            if (((a | b | c) & ~15) != 0) return all.contains(x + a, y + b, z + c);
            int i = (b << 8) | (c << 4) | a;
            return (cells[i >>> 6] & (1L << i)) != 0;
        }

        private void edge(Sections all, int a, int b, int c, int dx, int dy, int dz) {
            boolean side1 = dx == 0 ? contains(all, a, b + dy, c)
                : contains(all, a + dx, b, c);
            boolean side2 = dz == 0 ? contains(all, a, b + dy, c)
                : contains(all, a, b, c + dz);
            if (side1 != side2) return;
            boolean diagonal = contains(all, a + dx, b + dy, c + dz);
            if (diagonal && (side1 || (dx != 0 ? dx : dy) < 0)) return;
            int sx = a + Math.max(0, dx), sy = b + Math.max(0, dy), sz = c + Math.max(0, dz);
            int start = sx | sy << 5 | sz << 10;
            staged.add(start);
            staged.add(start + (dx == 0 ? 1 : dy == 0 ? 32 : 1024));
        }
    }
}
