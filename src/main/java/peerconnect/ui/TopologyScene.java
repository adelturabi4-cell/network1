package peerconnect.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A small software-rendered 3D model shared by the Swing and JavaFX windows. */
public final class TopologyScene {
    public enum Route { NONE, DIRECT, RELAY, CONTROL }

    private static final int MINT = 0x99f5cf;
    private static final int BRASS = 0xffcc8d;
    private static final double DEFAULT_YAW = -0.36;
    private static final double DEFAULT_PITCH = 0.57;
    private static final double PEER_X = 2.35;
    private static final double PEER_Z = 1.03;
    private static final double SERVER_Z = -1.64;
    private static final List<Face> HARDWARE = hardware();

    private double yaw = DEFAULT_YAW;
    private double pitch = DEFAULT_PITCH;
    private BufferedImage image;
    private float[] depth;

    public void orbit(double horizontal, double vertical) {
        yaw = Math.IEEEremainder(yaw + horizontal, Math.PI * 2);
        pitch = Math.max(0.27, Math.min(1.15, pitch + vertical));
    }

    public void reset() {
        yaw = DEFAULT_YAW;
        pitch = DEFAULT_PITCH;
    }

    public BufferedImage render(int width, int height, Route route, boolean serverOnline,
                                boolean localOnline, boolean peerOnline) {
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            depth = new float[width * height];
        }
        Graphics2D g = image.createGraphics();
        g.setPaint(new RadialGradientPaint(width * .5f, height * .56f, Math.max(width, height) * .61f,
                new float[]{0, .62f, 1}, new Color[]{new Color(0x294440), new Color(0x18292a), new Color(0x111c1e)}));
        g.fillRect(0, 0, width, height);
        g.dispose();

        Arrays.fill(depth, Float.NEGATIVE_INFINITY);
        Raster raster = new Raster(image, depth, yaw, pitch);
        HARDWARE.forEach(raster::draw);

        List<Face> signals = new ArrayList<>();
        int direct = route == Route.DIRECT ? MINT : 0x42645b;
        int relay = route == Route.RELAY ? BRASS : 0x51645a;
        trace(signals, -PEER_X, PEER_Z, -PEER_X, 2.02, direct);
        trace(signals, -PEER_X, 2.02, PEER_X, 2.02, direct);
        trace(signals, PEER_X, PEER_Z, PEER_X, 2.02, direct);
        trace(signals, -PEER_X, .48, -PEER_X, SERVER_Z, route == Route.CONTROL ? MINT : relay);
        trace(signals, -PEER_X, SERVER_Z, -.68, SERVER_Z, route == Route.CONTROL ? MINT : relay);
        trace(signals, PEER_X, .48, PEER_X, SERVER_Z, route == Route.CONTROL ? 0x79b7a4 : relay);
        trace(signals, PEER_X, SERVER_Z, .68, SERVER_Z, route == Route.CONTROL ? 0x79b7a4 : relay);
        if (route == Route.DIRECT) {
            box(signals, -.15, .065, 1.97, .31, .045, .10, .016, 0xe0ffe8, true);
        } else if (route == Route.RELAY) {
            box(signals, 1.42, .065, SERVER_Z - .046, .26, .045, .092, .014, 0xffefc9, true);
        }
        for (int unit = 0; unit < 3; unit++) {
            double y = .26 + unit * .37;
            box(signals, .376, y + .08, SERVER_Z + .570, .095, .043, .025, .008,
                    serverOnline ? MINT : 0x49625b, true);
        }
        indicator(signals, -PEER_X, localOnline);
        indicator(signals, PEER_X, peerOnline);
        signals.forEach(raster::draw);
        return image;
    }

    private static List<Face> hardware() {
        List<Face> mesh = new ArrayList<>();
        box(mesh, -3.83, -.34, -2.57, 7.66, .31, 5.14, .12, 0x233a37, false);
        box(mesh, -3.68, -.03, -2.42, 7.36, .054, 4.84, .024, 0x344f48, false);
        box(mesh, -3.58, .024, -2.32, 7.16, .03, 4.64, .013, 0x213d39, false);

        for (double x : new double[]{-3.55, 3.55}) {
            for (double z : new double[]{-2.29, 2.29}) {
                box(mesh, x - .17, -.50, z - .16, .34, .16, .32, .04, 0x293b37, false);
                box(mesh, x - .084, .025, z - .084, .168, .052, .168, .025, 0x71857b, false);
                box(mesh, x - .053, .077, z - .012, .106, .01, .024, .004, 0x263e37, false);
            }
        }
        for (int i = 0; i < 9; i++) {
            double x = 2.47 + i * .108;
            box(mesh, x, .054, -2.17, .044, .010, .32, .004, 0x162e2a, true);
            box(mesh, -x, .054, -2.17, .044, .010, .32, .004, 0x162e2a, true);
        }
        box(mesh, -.79, .054, SERVER_Z - .62, 1.58, .105, 1.24, .04, 0x566d63, false);
        box(mesh, -.66, .159, SERVER_Z - .51, 1.32, 1.25, 1.02, .055, 0x2c4842, false);
        for (int unit = 0; unit < 3; unit++) {
            double y = .26 + unit * .37;
            box(mesh, -.60, y, SERVER_Z + .48, 1.20, .28, .066, .025, 0x537167, false);
            for (int vent = 0; vent < 6; vent++) {
                box(mesh, -.46 + vent * .103, y + .092, SERVER_Z + .546,
                        .064, .036, .012, .005, 0x172c2a, true);
            }
            box(mesh, .345, y + .049, SERVER_Z + .546, .156, .106, .024, .012, 0x25433b, false);
        }
        box(mesh, -.69, 1.409, SERVER_Z - .53, 1.38, .12, 1.06, .035, 0x657f73, false);
        for (int vent = 0; vent < 7; vent++) {
            box(mesh, -.46 + vent * .139, 1.529, SERVER_Z - .31, .059, .011, .62, .004, 0x324d43, true);
        }
        workstation(mesh, -PEER_X);
        workstation(mesh, PEER_X);
        return List.copyOf(mesh);
    }

    private static void workstation(List<Face> mesh, double x) {
        box(mesh, x - .88, .054, PEER_Z - .61, 1.76, .11, 1.22, .055, 0x526d63, false);
        box(mesh, x - .34, .164, PEER_Z - .41, .68, .095, .54, .035, 0x769184, false);
        box(mesh, x - .12, .259, PEER_Z - .33, .24, .27, .20, .04, 0x627c71, false);
        box(mesh, x - .73, .523, PEER_Z - .40, 1.46, .90, .23, .052, 0x76978a, false);
        box(mesh, x - .65, .615, PEER_Z - .168, 1.30, .737, .022, .010, 0x102927, true);
        box(mesh, x - .48, .825, PEER_Z - .145, .86, .34, .009, .004, 0x25483d, true);
        box(mesh, x - .48, .825, PEER_Z - .135, .86, .059, .008, .003, 0x567969, true);
        for (int row = 0; row < 3; row++) {
            box(mesh, x - .40, .925 + row * .072, PEER_Z - .134,
                    .28 + (row % 2) * .23, .025, .009, .003, 0x729386, true);
        }
        box(mesh, x - .61, .164, PEER_Z + .15, 1.22, .069, .33, .025, 0x465d56, false);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                box(mesh, x - .53 + column * .12, .233, PEER_Z + .184 + row * .084,
                        .084, .024, .048, .006, 0x80918a, false);
            }
        }
    }

    private static void indicator(List<Face> mesh, double x, boolean online) {
        int color = online ? MINT : 0x68817a;
        box(mesh, x + .53, .557, PEER_Z - .154, .081, .031, .025, .006, color, true);
        box(mesh, x - .29, .055, 1.78, .58, .052, .096, .014, color, false);
    }

    private static void trace(List<Face> mesh, double x1, double z1, double x2, double z2, int color) {
        double width = Math.abs(x2 - x1);
        double length = Math.abs(z2 - z1);
        box(mesh, Math.min(x1, x2) - .055, .054, Math.min(z1, z2) - .055,
                width + .11, .011, length + .11, .004, 0x122a27, true);
        box(mesh, Math.min(x1, x2) - .023, .065, Math.min(z1, z2) - .023,
                width + .046, .014, length + .046, .005, color, true);
    }

    private static void box(List<Face> mesh, double x, double y, double z, double width, double height,
                            double length, double bevel, int color, boolean unlit) {
        Vertex[] bottom = ring(x, y, z, width, length, bevel);
        Vertex[] shoulder = ring(x, y + height - bevel, z, width, length, bevel);
        Vertex[] lid = ring(x + bevel / 2, y + height, z + bevel / 2, width - bevel, length - bevel, bevel / 2);
        for (int i = 0; i < bottom.length; i++) {
            int next = (i + 1) % bottom.length;
            face(mesh, color, unlit, bottom[i], shoulder[i], shoulder[next], bottom[next]);
            face(mesh, color, unlit, shoulder[i], lid[i], lid[next], shoulder[next]);
        }
        Vertex[] top = new Vertex[lid.length];
        for (int i = 0; i < lid.length; i++) {
            top[i] = lid[lid.length - 1 - i];
        }
        face(mesh, color, unlit, top);
    }

    private static Vertex[] ring(double x, double y, double z, double w, double d, double b) {
        return new Vertex[]{new Vertex(x + b, y, z), new Vertex(x + w - b, y, z),
                new Vertex(x + w, y, z + b), new Vertex(x + w, y, z + d - b),
                new Vertex(x + w - b, y, z + d), new Vertex(x + b, y, z + d),
                new Vertex(x, y, z + d - b), new Vertex(x, y, z + b)};
    }

    private static void face(List<Face> mesh, int color, boolean unlit, Vertex... vertices) {
        Vertex a = vertices[0];
        Vertex b = vertices[1];
        Vertex c = vertices[2];
        double nx = (b.y - a.y) * (c.z - a.z) - (b.z - a.z) * (c.y - a.y);
        double ny = (b.z - a.z) * (c.x - a.x) - (b.x - a.x) * (c.z - a.z);
        double nz = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        double light = unlit ? 1 : .50 + Math.max(0, (-.43 * nx + .84 * ny + .34 * nz) / length) * .68;
        int red = Math.min(255, (int) (((color >> 16) & 255) * light));
        int green = Math.min(255, (int) (((color >> 8) & 255) * light));
        int blue = Math.min(255, (int) ((color & 255) * light));
        mesh.add(new Face(vertices, red << 16 | green << 8 | blue));
    }

    private record Vertex(double x, double y, double z) { }
    private record Face(Vertex[] corners, int color) { }

    private static final class Raster {
        private final int width;
        private final int height;
        private final int[] pixels;
        private final float[] depth;
        private final double cy;
        private final double sy;
        private final double cp;
        private final double sp;
        private final double scale;
        private final Vertex[] projected = new Vertex[8];

        Raster(BufferedImage image, float[] depth, double yaw, double pitch) {
            width = image.getWidth();
            height = image.getHeight();
            pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            this.depth = depth;
            cy = Math.cos(yaw);
            sy = Math.sin(yaw);
            cp = Math.cos(pitch);
            sp = Math.sin(pitch);
            scale = Math.min(width / 9.8, height / 8.0);
        }

        void draw(Face face) {
            Vertex[] points = face.corners;
            for (int i = 0; i < points.length; i++) {
                Vertex p = points[i];
                double z = p.x * sy + p.z * cy;
                projected[i] = new Vertex(width * .5 + (p.x * cy - p.z * sy) * scale,
                        height * .54 - (p.y * cp - z * sp) * scale, p.y * sp + z * cp);
            }
            for (int i = 2; i < points.length; i++) {
                triangle(projected[0], projected[i - 1], projected[i], face.color);
            }
        }

        private void triangle(Vertex a, Vertex b, Vertex c, int color) {
            double area = edge(a, b, c.x, c.y);
            if (area <= .001) {
                return;
            }
            int left = Math.max(0, (int) Math.floor(Math.min(a.x, Math.min(b.x, c.x))));
            int right = Math.min(width - 1, (int) Math.ceil(Math.max(a.x, Math.max(b.x, c.x))));
            int top = Math.max(0, (int) Math.floor(Math.min(a.y, Math.min(b.y, c.y))));
            int bottom = Math.min(height - 1, (int) Math.ceil(Math.max(a.y, Math.max(b.y, c.y))));
            for (int y = top; y <= bottom; y++) {
                for (int x = left; x <= right; x++) {
                    double u = edge(b, c, x + .5, y + .5);
                    double v = edge(c, a, x + .5, y + .5);
                    double w = edge(a, b, x + .5, y + .5);
                    if (u >= 0 && v >= 0 && w >= 0) {
                        float z = (float) ((u * a.z + v * b.z + w * c.z) / area);
                        int index = y * width + x;
                        if (z >= depth[index]) {
                            depth[index] = z;
                            pixels[index] = color;
                        }
                    }
                }
            }
        }

        private static double edge(Vertex a, Vertex b, double x, double y) {
            return (x - a.x) * (b.y - a.y) - (y - a.y) * (b.x - a.x);
        }
    }
}
