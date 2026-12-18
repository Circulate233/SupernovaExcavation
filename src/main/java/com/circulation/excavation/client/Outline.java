package com.circulation.excavation.client;

import com.circulation.excavation.world.Sections;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Iterator;

final class Outline {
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
            Mesh mesh = meshes.get(key.longValue());
            if (mesh == null) {
                mesh = new Mesh(key);
                meshes.put(key.longValue(), mesh);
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
        building = null;
    }

    void clear() {
        meshes.clear();
        rebuild.clear();
        building = queued = null;
    }

    void draw(RenderLevelStageEvent event) {
        if (busy()) update();
        if (meshes.isEmpty()) return;
        var camera = event.getCamera().getPosition();
        Matrix4f pose = event.getPoseStack().last().pose();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.lineWidth(1.6F);
        try {
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            for (Mesh mesh : meshes.values()) {
                float x = (float) (mesh.x - camera.x);
                float y = (float) (mesh.y - camera.y);
                float z = (float) (mesh.z - camera.z);
                for (int i = 0; i < mesh.vertices.size(); i++) {
                    int v = mesh.vertices.getInt(i);
                    buffer.vertex(pose, x + (v & 31), y + (v >> 5 & 31), z + (v >> 10)).color(255, 255, 255, 255).endVertex();
                }
            }
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.lineWidth(1);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }
    private static final class Mesh {
        final int x, y, z;
        long[] cells;
        boolean live, dirty;
        IntArrayList vertices = new IntArrayList(), staged = new IntArrayList();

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
            IntArrayList previous = vertices;
            vertices = staged;
            staged = previous;
            dirty = false;
        }

        void build(Sections all) {
            staged.clear();
            for (int word = 0; word < 64; word++) {
                for (long set = cells[word]; set != 0; set &= set - 1) {
                    int i = word * 64 + Long.numberOfTrailingZeros(set);
                    int a = i & 15, b = i >> 8, c = i >> 4 & 15;
                    boolean west = contains(all, a - 1, b, c), east = contains(all, a + 1, b, c);
                    boolean down = contains(all, a, b - 1, c), up = contains(all, a, b + 1, c);
                    boolean north = contains(all, a, b, c - 1), south = contains(all, a, b, c + 1);
                    for (int u = -1; u <= 1; u += 2) {
                        boolean sideX = u < 0 ? west : east;
                        boolean sideY = u < 0 ? down : up;
                        for (int v = -1; v <= 1; v += 2) {
                            boolean sideZ = v < 0 ? north : south;
                            if (sideY == sideZ) edge(all, a, b, c, 0, u, v, sideY);
                            if (sideX == sideZ) edge(all, a, b, c, u, 0, v, sideX);
                            if (sideX == (v < 0 ? down : up)) edge(all, a, b, c, u, v, 0, sideX);
                        }
                    }
                }
            }
        }

        private boolean contains(Sections all, int a, int b, int c) {
            if (((a | b | c) & ~15) != 0) return all.contains(x + a, y + b, z + c);
            int index = b << 8 | c << 4 | a;
            return (cells[index >>> 6] & 1L << index) != 0;
        }

        private void edge(Sections all, int a, int b, int c, int dx, int dy, int dz, boolean adjacent) {
            if ((adjacent || (dx != 0 ? dx : dy) < 0) && contains(all, a + dx, b + dy, c + dz)) return;
            int sx = a + Math.max(0, dx), sy = b + Math.max(0, dy), sz = c + Math.max(0, dz);
            int start = sx | sy << 5 | sz << 10;
            staged.add(start);
            staged.add(start + (dx == 0 ? 1 : dy == 0 ? 32 : 1024));
        }
    }
}
