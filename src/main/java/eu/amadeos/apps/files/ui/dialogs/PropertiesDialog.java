package eu.amadeos.apps.files.ui.dialogs;

import eu.amadeos.apps.files.service.FileProperties;
import eu.amadeos.apps.files.service.FileProperties.Info;
import eu.amadeos.apps.files.service.FileProperties.Totals;
import eu.amadeos.apps.files.service.Formats;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Properties (Alt+Enter): name, type, location, size, dates, owner and permissions of one file or folder, or
 * the number and total size of several. The size of folders is counted in the background and can be stopped;
 * the owner changes the permissions with the check boxes, at once, as other file managers do.
 */
public final class PropertiesDialog {
    private static final PosixFilePermission[][] GRID = {
            {PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE},
            {PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_WRITE, PosixFilePermission.GROUP_EXECUTE},
            {PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_WRITE, PosixFilePermission.OTHERS_EXECUTE}};

    private final JDialog dialog;
    private final JPanel form = new JPanel(new GridBagLayout());
    private final GridBagConstraints c = new GridBagConstraints();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private boolean changed;

    private PropertiesDialog(Window parent, String title) {
        dialog = new JDialog(parent, "File Manager - " + title, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setName("properties");
        form.setOpaque(false);
        c.anchor = GridBagConstraints.FIRST_LINE_START;
        c.gridy = -1;
    }

    /**
     * Shows the properties of the paths and waits until the dialog is closed.
     *
     * @param icon the icon of the single file or folder, null for several
     * @return whether the permissions were changed, so the panel reads the folder again
     */
    public static boolean show(Component parent, List<Path> paths, Icon icon) {
        if (paths.isEmpty()) return false;
        Window window = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        if (window == null && parent instanceof Window w) window = w;
        String title = paths.size() == 1 ? "Properties of " + name(paths.getFirst()) : "Properties of " + paths.size() + " items";
        PropertiesDialog d = new PropertiesDialog(window, title);
        if (paths.size() == 1) {
            try {
                d.single(FileProperties.read(paths.getFirst()), icon);
            } catch (IOException | RuntimeException e) {
                JOptionPane.showMessageDialog(parent, "The properties of " + paths.getFirst() + " cannot be read:\n"
                        + e.getMessage(), "File Manager - Error", JOptionPane.ERROR_MESSAGE);
                return false;
            }
        } else {
            d.several(paths);
        }
        d.open(parent);
        return d.changed;
    }

    // --8<-- [start:single]
    private void single(Info info, Icon icon) {
        String title = info.location() == null ? "File System (" + info.name() + ")" : info.name();
        JLabel name = new JLabel(title, icon, SwingConstants.LEADING);
        name.setName("properties.name");
        name.setFont(name.getFont().deriveFont(Font.BOLD, name.getFont().getSize2D() + 2f));
        name.setIconTextGap(8);
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new Insets(0, 0, 10, 0);
        form.add(name, c);
        c.gridwidth = 1;

        row("Type:", info.type());
        if (info.symlink()) row("Link to:", info.linkTarget().toString());
        if (info.location() != null) row("Location:", info.location().toString());
        if (info.directory()) {
            JLabel size = row("Size:", "Counting …");
            JLabel contains = row("Contains:", "");
            count(List.of(info.path()), size, contains, true);
        } else if (!info.brokenLink()) {
            row("Size:", sizeText(info.size()));
        }
        separator();
        if (info.created() != null) row("Created:", date(info.created()));
        row("Modified:", date(info.modified()));
        row("Accessed:", date(info.accessed()));
        separator();
        if (!info.owner().isEmpty()) row("Owner:", info.owner());
        if (!info.group().isEmpty()) row("Group:", info.group());
        if (!info.fileSystem().isEmpty()) row("File system:", info.fileSystem());
        if (info.permissions() != null) permissions(info);
    }
    // --8<-- [end:single]

    private void several(List<Path> paths) {
        int folders = 0;
        for (Path p : paths) if (java.nio.file.Files.isDirectory(p)) folders++;
        int files = paths.size() - folders;
        JLabel name = new JLabel(Formats.count(paths.size(), "item") + " selected");
        name.setFont(name.getFont().deriveFont(Font.BOLD, name.getFont().getSize2D() + 2f));
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new Insets(0, 0, 10, 0);
        form.add(name, c);
        c.gridwidth = 1;
        List<String> parts = new ArrayList<>();
        if (files > 0) parts.add(Formats.count(files, "file"));
        if (folders > 0) parts.add(Formats.count(folders, "folder"));
        row("Selected:", String.join(", ", parts));
        Path parent = paths.getFirst().getParent();
        boolean sameFolder = parent != null && paths.stream().allMatch(p -> parent.equals(p.getParent()));
        if (sameFolder) row("Location:", parent.toString());
        JLabel size = row("Total size:", "Counting …");
        JLabel contains = row("In all:", "");
        count(paths, size, contains, false);
    }

    // --8<-- [start:count]
    /** Counts in the background; a Stop button next to the size ends it, and so does closing the dialog. */
    private void count(List<Path> paths, JLabel size, JLabel contains, boolean oneFolder) {
        size.setName("properties.size");
        contains.setName("properties.contains");
        JButton stop = new JButton("Stop");
        stop.setName("properties.stop");
        stop.setMargin(new Insets(0, 6, 0, 6));
        stop.addActionListener(e -> cancelled.set(true));
        JPanel line = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        line.setOpaque(false);
        Container holder = size.getParent();
        GridBagLayout layout = (GridBagLayout) holder.getLayout();
        GridBagConstraints at = layout.getConstraints(size);
        holder.remove(size);
        line.add(size);
        line.add(Box.createHorizontalStrut(10));
        line.add(stop);
        holder.add(line, at);

        SwingWorker<Totals, Totals> worker = new SwingWorker<>() {
            @Override
            protected Totals doInBackground() {
                return FileProperties.count(paths, cancelled::get, this::publish);
            }

            @Override
            protected void process(List<Totals> chunks) {
                show(chunks.getLast(), false);
            }

            @Override
            protected void done() {
                try {
                    show(get(), true);
                } catch (Exception e) {
                    size.setText("Cannot be counted: " + e.getMessage());
                }
                stop.setVisible(false);
            }

            private void show(Totals t, boolean finished) {
                boolean stopped = finished && cancelled.get();
                size.setText(sizeText(t.bytes()) + (finished ? (stopped ? "  (stopped: at least this much)" : "") : "  …"));
                long folders = oneFolder ? Math.max(0, t.folders() - 1) : t.folders();
                String text = Formats.count((int) Math.min(Integer.MAX_VALUE, t.files()), "file") + ", "
                        + Formats.count((int) Math.min(Integer.MAX_VALUE, folders), "folder");
                if (t.unreadable() > 0) text += " (" + t.unreadable() + " not readable)";
                contains.setText(text);
                dialog.pack();
            }
        };
        worker.execute();
    }
    // --8<-- [end:count]

    // --8<-- [start:permissions]
    private void permissions(Info info) {
        Set<PosixFilePermission> current = EnumSet.noneOf(PosixFilePermission.class);
        current.addAll(info.permissions());
        JPanel grid = new JPanel(new GridLayout(4, 4, 8, 0));
        grid.setOpaque(false);
        grid.setName("properties.permissions");
        String execute = info.directory() ? "Open" : "Run";
        grid.add(new JLabel(""));
        for (String head : new String[]{"Read", "Write", execute}) grid.add(new JLabel(head, SwingConstants.CENTER));
        JLabel octal = new JLabel();
        JLabel error = new JLabel(" ");
        error.setForeground(UIManager.getColor("Component.error.focusedBorderColor") != null
                ? UIManager.getColor("Component.error.focusedBorderColor") : new Color(0xC0392B));
        String[] who = {"Owner", "Group", "Others"};
        List<JCheckBox> boxes = new ArrayList<>();
        for (int r = 0; r < 3; r++) {
            grid.add(new JLabel(who[r] + ":"));
            for (int col = 0; col < 3; col++) {
                PosixFilePermission permission = GRID[r][col];
                JCheckBox box = new JCheckBox();
                box.setName("properties." + permission.name().toLowerCase(java.util.Locale.ROOT));
                box.setOpaque(false);
                box.setHorizontalAlignment(SwingConstants.CENTER);
                box.setSelected(current.contains(permission));
                box.setEnabled(info.canChange());
                box.addActionListener(e -> {
                    Set<PosixFilePermission> wanted = EnumSet.noneOf(PosixFilePermission.class);
                    wanted.addAll(current);
                    if (box.isSelected()) wanted.add(permission);
                    else wanted.remove(permission);
                    try {
                        FileProperties.setPermissions(info.path(), wanted);
                        current.clear();
                        current.addAll(wanted);
                        changed = true;
                        error.setText(" ");
                    } catch (IOException | RuntimeException ex) {
                        box.setSelected(!box.isSelected());
                        error.setText("Not changed: " + ex.getMessage());
                    }
                    octal.setText(octalText(current));
                });
                boxes.add(box);
                grid.add(box);
            }
        }
        octal.setText(octalText(current));
        separator();
        c.gridy++;
        c.gridx = 0;
        c.insets = new Insets(3, 0, 3, 12);
        form.add(new JLabel("Permissions:"), c);
        c.gridx = 1;
        form.add(grid, c);
        octal.setName("properties.octal");
        c.gridy++;
        form.add(octal, c);
        if (!info.canChange()) {
            c.gridy++;
            form.add(new JLabel("Only " + (info.owner().isEmpty() ? "the owner" : info.owner())
                    + " can change the permissions."), c);
        }
        c.gridy++;
        form.add(error, c);
    }
    // --8<-- [end:permissions]

    private static String octalText(Set<PosixFilePermission> permissions) {
        return FileProperties.octal(permissions) + "  (" + java.nio.file.attribute.PosixFilePermissions.toString(permissions) + ")";
    }

    /** A label and a value that can be selected and copied. */
    private JLabel row(String label, String value) {
        c.gridy++;
        c.gridx = 0;
        c.insets = new Insets(3, 0, 3, 12);
        c.fill = GridBagConstraints.NONE;
        c.weightx = 0;
        JLabel key = new JLabel(label);
        form.add(key, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        JLabel text = new JLabel(value);
        form.add(text, c);
        c.fill = GridBagConstraints.NONE;
        c.weightx = 0;
        return text;
    }

    private void separator() {
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(6, 0, 6, 0);
        form.add(new JSeparator(), c);
        c.gridwidth = 1;
        c.fill = GridBagConstraints.NONE;
    }

    private void open(Component parent) {
        JButton close = new JButton("Close");
        close.setName("properties.close");
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        buttons.setOpaque(false);
        buttons.add(close);
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                cancelled.set(true);
            }
        });
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(Math.max(420, dialog.getWidth()), dialog.getHeight()));
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    private static String sizeText(long bytes) {
        String shortSize = Formats.size(bytes);
        String exact = String.format("%,d bytes", bytes);
        return bytes < 1024 ? exact : shortSize + " (" + exact + ")";
    }

    private static String date(Instant instant) {
        return instant == null ? "" : java.time.format.DateTimeFormatter
                .ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM).format(instant.atZone(java.time.ZoneId.systemDefault()));
    }

    private static String name(Path path) {
        return path.getFileName() == null ? path.toString() : path.getFileName().toString();
    }
}
