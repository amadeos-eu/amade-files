package eu.amadeos.apps.files.ui.panel;

import eu.amadeos.apps.files.domain.FileEntry;
import eu.amadeos.apps.files.domain.Place;

import javax.swing.*;
import java.awt.*;

/**
 * Small vector icons for the panel lines, drawn in the Motif manner with a dark outline.
 */
public final class FileIcons {
    static final int SIZE = 16;

    private static final Icon FOLDER = new Painted((g, link) -> folder(g), false);
    private static final Icon FOLDER_LINK = new Painted((g, link) -> folder(g), true);
    private static final Icon PARENT = new Painted((g, link) -> parent(g), false);
    private static final Icon FILE = new Painted((g, link) -> page(g, new Color(0xF4F4EE)), false);
    private static final Icon FILE_LINK = new Painted((g, link) -> page(g, new Color(0xF4F4EE)), true);
    private static final Icon PROGRAM = new Painted((g, link) -> program(g), false);
    private static final Icon OTHER = new Painted((g, link) -> page(g, new Color(0xB8B8B8)), false);
    private static final Icon HOME = new Painted((g, link) -> home(g), false);
    private static final Icon TRASH = new Painted((g, link) -> trash(g), false);
    private static final Icon DISK = new Painted((g, link) -> disk(g), false);
    private static final Icon MEDIA = new Painted((g, link) -> media(g), false);
    private static final Icon NETWORK = new Painted((g, link) -> network(g), false);
    private static final Icon SERVER = new Painted((g, link) -> server(g), false);
    private static final Icon SHARE = new Painted((g, link) -> share(g), false);
    private static final Icon CONNECT = new Painted((g, link) -> connect(g), false);

    private FileIcons() {
    }

    public static Icon of(FileEntry entry) {
        return switch (entry.kind()) {
            case PARENT -> PARENT;
            case DIRECTORY -> entry.symlink() ? FOLDER_LINK : FOLDER;
            case FILE -> entry.executable() ? PROGRAM : entry.symlink() ? FILE_LINK : FILE;
            case OTHER -> OTHER;
        };
    }

    /** The folder icon for folders of the tree. */
    static Icon folder() {
        return FOLDER;
    }

    public static Icon of(Place.Kind kind) {
        return switch (kind) {
            case HOME -> HOME;
            case TRASH -> TRASH;
            case ROOT -> DISK;
            case MEDIA -> MEDIA;
            case NETWORK -> NETWORK;
            case SERVER -> SERVER;
            case SHARE -> SHARE;
            case CONNECT -> CONNECT;
        };
    }

    private interface Painter {
        void paint(Graphics2D g, boolean link);
    }

    private record Painted(Painter painter, boolean link) implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y);
            painter.paint(g2, link);
            if (link) linkArrow(g2);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }
    }

    private static void folder(Graphics2D g) {
        g.setColor(new Color(0xD9B45A));
        g.fillRect(1, 3, 6, 3);
        g.fillRect(1, 5, 14, 9);
        g.setColor(new Color(0xEFD28A));
        g.fillRect(2, 6, 12, 2);
        g.setColor(new Color(0x6B5320));
        g.drawRect(1, 5, 14, 9);
        g.drawLine(1, 3, 6, 3);
        g.drawLine(1, 3, 1, 5);
        g.drawLine(6, 3, 7, 5);
    }

    private static void parent(Graphics2D g) {
        folder(g);
        g.setColor(new Color(0x30425A));
        g.fillPolygon(new int[]{8, 4, 12}, new int[]{6, 10, 10}, 3);
        g.fillRect(7, 10, 3, 3);
    }

    private static void page(Graphics2D g, Color paper) {
        g.setColor(paper);
        g.fillPolygon(new int[]{3, 10, 13, 13, 3}, new int[]{1, 1, 4, 15, 15}, 5);
        g.setColor(new Color(0x505050));
        g.drawPolygon(new int[]{3, 10, 13, 13, 3}, new int[]{1, 1, 4, 15, 15}, 5);
        g.drawLine(10, 1, 10, 4);
        g.drawLine(10, 4, 13, 4);
        g.setColor(new Color(0xA0A0A0));
        for (int y = 7; y <= 12; y += 2) g.drawLine(5, y, 11, y);
    }

    private static void program(Graphics2D g) {
        g.setColor(new Color(0xE8E8E0));
        g.fillRect(1, 2, 14, 12);
        g.setColor(new Color(0x4A6B82));
        g.fillRect(1, 2, 14, 3);
        g.setColor(new Color(0x404040));
        g.drawRect(1, 2, 14, 12);
        g.setColor(new Color(0x2E7D32));
        g.drawLine(4, 8, 6, 10);
        g.drawLine(6, 10, 4, 12);
        g.drawLine(8, 12, 11, 12);
    }

    private static void home(Graphics2D g) {
        g.setColor(new Color(0xE8D8B0));
        g.fillRect(3, 7, 10, 8);
        g.setColor(new Color(0xB04A3A));
        g.fillPolygon(new int[]{1, 8, 15}, new int[]{8, 1, 8}, 3);
        g.setColor(new Color(0x404040));
        g.drawRect(3, 7, 10, 8);
        g.drawPolygon(new int[]{1, 8, 15}, new int[]{8, 1, 8}, 3);
        g.setColor(new Color(0x6B5320));
        g.fillRect(7, 10, 3, 5);
    }

    private static void trash(Graphics2D g) {
        g.setColor(new Color(0xC8CCD0));
        g.fillPolygon(new int[]{3, 13, 12, 4}, new int[]{4, 4, 15, 15}, 4);
        g.setColor(new Color(0x404040));
        g.drawPolygon(new int[]{3, 13, 12, 4}, new int[]{4, 4, 15, 15}, 4);
        g.drawLine(2, 3, 14, 3);
        g.drawLine(6, 1, 10, 1);
        for (int x = 6; x <= 10; x += 2) g.drawLine(x, 6, x, 13);
    }

    private static void disk(Graphics2D g) {
        g.setColor(new Color(0xB8BCC4));
        g.fillRect(1, 5, 14, 7);
        g.setColor(new Color(0x404040));
        g.drawRect(1, 5, 14, 7);
        g.setColor(new Color(0x2E7D32));
        g.fillRect(11, 9, 2, 2);
    }

    private static void media(Graphics2D g) {
        g.setColor(new Color(0x3A5E8C));
        g.fillRect(1, 4, 10, 8);
        g.setColor(new Color(0xD0D0D0));
        g.fillRect(11, 6, 4, 4);
        g.setColor(new Color(0x404040));
        g.drawRect(1, 4, 10, 8);
        g.drawRect(11, 6, 4, 4);
    }

    /** A globe. */
    private static void network(Graphics2D g) {
        g.setColor(new Color(0x6FA0C8));
        g.fillOval(1, 1, 14, 14);
        g.setColor(new Color(0x5C8A3A));
        g.fillPolygon(new int[]{4, 8, 7, 4}, new int[]{4, 3, 8, 9}, 4);
        g.fillPolygon(new int[]{9, 13, 12, 9}, new int[]{7, 8, 12, 13}, 4);
        g.setColor(new Color(0x404040));
        g.drawOval(1, 1, 14, 14);
        g.drawLine(1, 8, 15, 8);
        g.drawOval(5, 1, 6, 14);
    }

    /** A NAS box with two drive bays and a light. */
    private static void server(Graphics2D g) {
        g.setColor(new Color(0x505860));
        g.fillRect(3, 1, 10, 14);
        g.setColor(new Color(0x9AA4AE));
        g.fillRect(5, 3, 6, 4);
        g.fillRect(5, 8, 6, 4);
        g.setColor(new Color(0x3CC060));
        g.fillRect(6, 13, 2, 1);
        g.setColor(new Color(0x404040));
        g.drawRect(3, 1, 10, 14);
    }

    /** A folder on a network cable. */
    private static void share(Graphics2D g) {
        g.setColor(new Color(0xE0B850));
        g.fillRect(1, 3, 13, 9);
        g.setColor(new Color(0x404040));
        g.drawRect(1, 3, 13, 9);
        g.drawLine(1, 3, 5, 3);
        g.drawLine(8, 12, 8, 15);
        g.drawLine(4, 15, 12, 15);
    }

    /** A green plus. */
    private static void connect(Graphics2D g) {
        g.setColor(new Color(0x3A7A3A));
        g.fillRect(7, 2, 3, 12);
        g.fillRect(2, 7, 13, 3);
    }

    private static void linkArrow(Graphics2D g) {
        g.setColor(Color.WHITE);
        g.fillRect(0, 9, 7, 7);
        g.setColor(new Color(0x303030));
        g.drawRect(0, 9, 6, 6);
        g.drawLine(2, 13, 4, 11);
        g.drawLine(3, 11, 4, 11);
        g.drawLine(4, 11, 4, 12);
    }
}
