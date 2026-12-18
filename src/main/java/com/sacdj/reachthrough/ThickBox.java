package com.sacdj.reachthrough;

import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.core.Direction;

/**
 * Boxes with thick outlines for Meteor's 3D renderer (its own lines are always 1 pixel). A thick edge is a square bar
 * around the edge, stretched by half the thickness at both ends so the corners close. Thickness is in blocks
 * (0.0625 = one texture pixel); 0 = the normal thin lines.
 */
public final class ThickBox {
    private ThickBox() {}

    /** A whole box: sides and / or outline, like Renderer3D.box. */
    public static void box(Renderer3D r, double x1, double y1, double z1, double x2, double y2, double z2,
                           Color side, Color line, ShapeMode mode, double thickness) {
        if (mode.sides()) r.boxSides(x1, y1, z1, x2, y2, z2, side, 0);
        if (!mode.lines()) return;
        if (thickness <= 0) {
            r.boxLines(x1, y1, z1, x2, y2, z2, line, 0);
            return;
        }
        double[] xs = {x1, x2}, ys = {y1, y2}, zs = {z1, z2};
        for (double y : ys) for (double z : zs) edge(r, x1, y, z, x2, y, z, line, thickness);
        for (double x : xs) for (double z : zs) edge(r, x, y1, z, x, y2, z, line, thickness);
        for (double x : xs) for (double y : ys) edge(r, x, y, z1, x, y, z2, line, thickness);
    }

    /** One face of a box (the side facing dir): its quad and / or its 4 edges. */
    public static void face(Renderer3D r, double x1, double y1, double z1, double x2, double y2, double z2, Direction dir,
                            Color side, Color line, ShapeMode mode, double thickness) {
        switch (dir) {
            case UP -> y1 = y2;
            case DOWN -> y2 = y1;
            case EAST -> x1 = x2;
            case WEST -> x2 = x1;
            case SOUTH -> z1 = z2;
            case NORTH -> z2 = z1;
        }
        if (mode.sides()) {
            if (y1 == y2) r.quadHorizontal(x1, y1, z1, x2, z2, side);
            else if (x1 == x2) r.quad(x1, y1, z1, x1, y2, z1, x1, y2, z2, x1, y1, z2, side);
            else r.quadVertical(x1, y1, z1, x2, y2, z2, side);
        }
        if (!mode.lines()) return;
        // the 4 edges of the flat face (zero-length "edges" along its flat axis are skipped)
        double[] xs = {x1, x2}, ys = {y1, y2}, zs = {z1, z2};
        if (x1 != x2) for (double y : unique(ys)) for (double z : unique(zs)) edge(r, x1, y, z, x2, y, z, line, thickness);
        if (y1 != y2) for (double x : unique(xs)) for (double z : unique(zs)) edge(r, x, y1, z, x, y2, z, line, thickness);
        if (z1 != z2) for (double x : unique(xs)) for (double y : unique(ys)) edge(r, x, y, z1, x, y, z2, line, thickness);
    }

    private static double[] unique(double[] v) {
        return v[0] == v[1] ? new double[] {v[0]} : v;
    }

    /** One axis-aligned edge: a thin line, or a square bar thickness wide. */
    public static void edge(Renderer3D r, double ax, double ay, double az, double bx, double by, double bz, Color c, double thickness) {
        double h = thickness / 2;
        if (h <= 0) {
            r.line(ax, ay, az, bx, by, bz, c);
            return;
        }
        double[] p = {ax, ay, az}, q = {bx, by, bz};
        int axis = ax != bx ? 0 : ay != by ? 1 : 2;
        int o1 = axis == 0 ? 1 : 0, o2 = axis == 2 ? 1 : 2;
        double sign = Math.signum(q[axis] - p[axis]);
        if (sign == 0) sign = 1;
        p[axis] -= sign * h;
        q[axis] += sign * h;
        double[][] ring = {{-h, -h}, {h, -h}, {h, h}, {-h, h}};
        for (int i = 0; i < 4; i++) {
            double[] u = ring[i], v = ring[(i + 1) % 4];
            double[] p1 = p.clone(), q1 = q.clone(), q2 = q.clone(), p2 = p.clone();
            p1[o1] += u[0]; p1[o2] += u[1];
            q1[o1] += u[0]; q1[o2] += u[1];
            q2[o1] += v[0]; q2[o2] += v[1];
            p2[o1] += v[0]; p2[o2] += v[1];
            r.quad(p1[0], p1[1], p1[2], q1[0], q1[1], q1[2], q2[0], q2[1], q2[2], p2[0], p2[1], p2[2], c);
        }
    }
}
