package com.circulation.excavation.client;

import com.circulation.excavation.world.Sections;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.opengl.GL11;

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
            if (!rebuild.getFirst().build(building)) return;
            rebuild.removeFirst();
            if (!rebuild.isEmpty() && System.nanoTime() - deadline >= 0) return;
        }
        Iterator<Mesh> it = meshes.values().iterator();
        while (it.hasNext()) {
            Mesh mesh = it.next();
            if (!mesh.live) {
                mesh.dispose();
                it.remove();
            } else mesh.commit();
        }
        building = null;
    }

    void clear() {
        for (Mesh mesh : meshes.values()) mesh.dispose();
        meshes.clear();
        rebuild.clear();
        building = queued = null;
    }

    void draw(Entity camera, float partial) {
        if (busy()) update();
        if (meshes.isEmpty()) return;
        double x = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * partial;
        double y = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * partial;
        double z = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * partial;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glLineWidth(1.6F);
            GL11.glColor4f(1, 1, 1, 1);
            for (Mesh mesh : meshes.values()) {
                if (mesh.list == 0) continue;
                GlStateManager.pushMatrix();
                GlStateManager.translate(mesh.x - x, mesh.y - y, mesh.z - z);
                GlStateManager.callList(mesh.list);
                GlStateManager.popMatrix();
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    private static final class Mesh {
        final int x, y, z;
        long[] cells;
        boolean live, dirty;
        int list, staged;

        Mesh(long key) {
            BlockPos section = BlockPos.fromLong(key);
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
            if (staged == 0) return;
            if (list != 0) GlStateManager.glDeleteLists(list, 1);
            list = staged;
            staged = 0;
            dirty = false;
        }

        void dispose() {
            if (list != 0) GlStateManager.glDeleteLists(list, 1);
            if (staged != 0) GlStateManager.glDeleteLists(staged, 1);
        }

        boolean build(Sections all) {
            staged = GL11.glGenLists(1);
            if (staged == 0) return false;
            GlStateManager.glNewList(staged, GL11.GL_COMPILE);
            GlStateManager.glBegin(GL11.GL_LINES);
            for (int word = 0; word < 64; word++) {
                for (long set = cells[word]; set != 0; set &= set - 1) {
                    int i = word * 64 + Long.numberOfTrailingZeros(set);
                    int a = i & 15, b = i >> 8, c = i >> 4 & 15;
                    for (int u = -1; u <= 1; u += 2) {
                        for (int v = -1; v <= 1; v += 2) {
                            edge(all, a, b, c, 0, u, v);
                            edge(all, a, b, c, u, 0, v);
                            edge(all, a, b, c, u, v, 0);
                        }
                    }
                }
            }
            GlStateManager.glEnd();
            GlStateManager.glEndList();
            return true;
        }

        private void edge(Sections all, int a, int b, int c, int dx, int dy, int dz) {
            boolean side1 = dx == 0 ? all.contains(x + a, y + b + dy, z + c)
                : all.contains(x + a + dx, y + b, z + c);
            boolean side2 = dz == 0 ? all.contains(x + a, y + b + dy, z + c)
                : all.contains(x + a, y + b, z + c + dz);
            if (side1 != side2) return;
            boolean diagonal = all.contains(x + a + dx, y + b + dy, z + c + dz);
            if (diagonal && (side1 || (dx != 0 ? dx : dy) < 0)) return;
            int sx = a + Math.max(0, dx), sy = b + Math.max(0, dy), sz = c + Math.max(0, dz);
            GlStateManager.glVertex3f(sx, sy, sz);
            GlStateManager.glVertex3f(sx + (dx == 0 ? 1 : 0), sy + (dy == 0 ? 1 : 0), sz + (dz == 0 ? 1 : 0));
        }
    }
}
