package eu.amadeos.apps.files.ui.main;

import eu.amadeos.apps.files.domain.ClipboardFiles;
import eu.amadeos.apps.files.domain.FileEntry;
import eu.amadeos.apps.files.domain.Place;
import eu.amadeos.apps.files.domain.Side;
import eu.amadeos.apps.files.service.ArchiveService;
import eu.amadeos.apps.files.ui.panel.FileIcons;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.List;

/**
 * The context menus of the lines, of the free space of a panel and of the folders in the tree. The
 * right mouse button first makes the line or folder the selection, so the commands work on it as
 * they do from the menu bar and the keyboard.
 */
final class ContextMenus {
    private final MainWindow window;
    private MainPresenter presenter;

    ContextMenus(MainWindow window) {
        this.window = window;
    }

    void bind(MainPresenter presenter) {
        this.presenter = presenter;
    }

    /** A file or folder in a panel. */
    JPopupMenu line(Side side, FileEntry entry, boolean inTrash) {
        JPopupMenu menu = new JPopupMenu();
        if (inTrash) {
            menu.add(item("Restore", null, presenter::restore));
            menu.add(item("Delete Permanently…", key(KeyEvent.VK_DELETE, InputEvent.SHIFT_DOWN_MASK), presenter::deletePermanently));
            menu.addSeparator();
            menu.add(item("Empty Trash…", null, presenter::emptyTrash));
            menu.add(item("Copy Path", key(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), presenter::copyPaths));
            return menu;
        }
        boolean folder = entry.isDirectory();
        JMenuItem open = item("Open", key(KeyEvent.VK_ENTER, 0), () -> presenter.open(side, entry));
        open.setFont(open.getFont().deriveFont(Font.BOLD));
        menu.add(open);
        if (folder) menu.add(item("Open in New Window", null, () -> presenter.openInNewWindow(entry.path())));
        if (folder && window.isTreeView()) menu.add(item("Open in Two Panels", null, () -> presenter.openInPanels(entry.path())));
        if (!folder) {
            menu.add(item("View", key(KeyEvent.VK_F3, 0), presenter::view));
            menu.add(item("Edit in Text Editor", key(KeyEvent.VK_F4, 0), presenter::edit));
        }
        if (!folder && ArchiveService.isArchive(entry.name())) {
            menu.addSeparator();
            menu.add(item("Extract Here", null, presenter::extractHere));
            menu.add(item("Extract To…", null, presenter::extractTo));
        }
        if (folder) {
            // Inside the folder, so without F7 and Shift+F4, which work on the folder the panel shows.
            menu.addSeparator();
            menu.add(item("New Folder…", null, () -> presenter.newFolderIn(entry.path())));
            menu.add(item("New File…", null, () -> presenter.newFileIn(entry.path())));
        }
        menu.addSeparator();
        addClipboard(menu, true);
        JMenuItem paste = folder ? item("Paste into Folder", null, () -> presenter.pasteInto(entry.path()))
                : item("Paste", key(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK), presenter::paste);
        paste.setEnabled(hasFiles());
        menu.add(paste);
        menu.addSeparator();
        menu.add(item("Rename…", key(KeyEvent.VK_F2, 0), presenter::rename));
        menu.add(item("Compress…", null, presenter::compress));
        menu.add(item("Move to Trash", key(KeyEvent.VK_DELETE, 0), presenter::moveToTrash));
        menu.add(item("Delete Permanently…", key(KeyEvent.VK_DELETE, InputEvent.SHIFT_DOWN_MASK), presenter::deletePermanently));
        menu.addSeparator();
        if (folder) menu.add(item("Open Terminal Here", null, () -> presenter.openTerminal(entry.path())));
        menu.add(item("Copy Path", key(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), presenter::copyPaths));
        menu.addSeparator();
        menu.add(item("Properties…", key(KeyEvent.VK_ENTER, InputEvent.ALT_DOWN_MASK), presenter::properties));
        return menu;
    }

    /** The free space of a panel below its lines: the folder itself. */
    JPopupMenu folderSpace(Path dir, boolean inTrash) {
        JPopupMenu menu = new JPopupMenu();
        if (inTrash) {
            menu.add(item("Empty Trash…", null, presenter::emptyTrash));
        } else {
            menu.add(item("New Folder…", key(KeyEvent.VK_F7, 0), presenter::newFolder));
            menu.add(item("New File…", key(KeyEvent.VK_F4, InputEvent.SHIFT_DOWN_MASK), presenter::newFile));
            JMenuItem paste = item("Paste", key(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK), presenter::paste);
            paste.setEnabled(hasFiles());
            menu.add(paste);
            menu.addSeparator();
            menu.add(item("Open Terminal Here", null, () -> presenter.openTerminal(dir)));
        }
        menu.addSeparator();
        JCheckBoxMenuItem hidden = new JCheckBoxMenuItem("Show Hidden Files", window.isShowingHidden());
        hidden.setAccelerator(key(KeyEvent.VK_H, InputEvent.CTRL_DOWN_MASK));
        hidden.addActionListener(e -> presenter.setShowHidden(hidden.isSelected()));
        menu.add(hidden);
        menu.add(item("Refresh", key(KeyEvent.VK_R, InputEvent.CTRL_DOWN_MASK), presenter::refresh));
        if (dir != null) {
            menu.addSeparator();
            menu.add(item("Copy Path", null, () -> presenter.copyPath(dir)));
            if (!inTrash) menu.add(item("Properties…", key(KeyEvent.VK_ENTER, InputEvent.ALT_DOWN_MASK), () -> presenter.propertiesOf(dir)));
        }
        return menu;
    }

    /** A folder in the tree; {@code place} for home, trash, file system and media, which stay where they are. */
    JPopupMenu treeFolder(Path dir, Place place) {
        JPopupMenu menu = new JPopupMenu();
        if (place != null && place.kind() == Place.Kind.TRASH) {
            menu.add(item("Empty Trash…", null, presenter::emptyTrash));
            menu.add(item("Open in Two Panels", null, () -> presenter.openInPanels(dir)));
            menu.addSeparator();
            menu.add(item("Copy Path", null, () -> presenter.copyPath(dir)));
            return menu;
        }
        if (place != null && (place.isVirtual() || place.kind() == Place.Kind.SHARE)) {
            JPopupMenu network = networkMenu(dir, place);
            if (network != null) return network;
        }
        // --8<-- [start:drive-menu]
        if (place != null && place.needsMount()) {
            JMenuItem mount = item("Mount and Open", null, () -> presenter.mount(place, true));
            mount.setFont(mount.getFont().deriveFont(Font.BOLD));
            menu.add(mount);
            menu.add(item("Mount", null, () -> presenter.mount(place, false)));
            menu.addSeparator();
            addFormat(menu, place);
            menu.add(item(ejectText(place), null, () -> presenter.eject(place)));
            return menu;
        }
        // --8<-- [end:drive-menu]
        menu.add(item("Open in New Window", null, () -> presenter.openInNewWindow(dir)));
        menu.add(item("Open in Two Panels", null, () -> presenter.openInPanels(dir)));
        menu.addSeparator();
        menu.add(item("New Folder…", key(KeyEvent.VK_F7, 0), presenter::newFolder));
        menu.add(item("New File…", key(KeyEvent.VK_F4, InputEvent.SHIFT_DOWN_MASK), presenter::newFile));
        JMenuItem paste = item("Paste into Folder", key(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK), () -> presenter.pasteInto(dir));
        paste.setEnabled(hasFiles());
        menu.add(paste);
        menu.addSeparator();
        boolean movable = place == null;
        addClipboard(menu, movable);
        menu.add(enabled(item("Rename…", key(KeyEvent.VK_F2, 0), presenter::rename), movable));
        menu.add(enabled(item("Compress…", null, presenter::compress), place == null || place.kind() != Place.Kind.ROOT));
        menu.add(enabled(item("Move to Trash", key(KeyEvent.VK_DELETE, 0), presenter::moveToTrash), movable));
        menu.addSeparator();
        menu.add(item("Open Terminal Here", null, () -> presenter.openTerminal(dir)));
        menu.add(item("Copy Path", key(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                () -> presenter.copyPath(dir)));
        if (place != null && place.drive() != null) {
            menu.addSeparator();
            addFormat(menu, place);
            menu.add(item("Unmount", null, () -> presenter.unmount(place)));
            menu.add(item(ejectText(place), null, () -> presenter.eject(place)));
        }
        if (presenter.isOnNetwork(dir)) {
            menu.add(item("Copy Network Address", null, () -> presenter.copyNetworkAddress(dir, null)));
        }
        // --8<-- [start:share-menu]
        if (place != null && place.kind() == Place.Kind.SHARE) {
            menu.addSeparator();
            menu.add(item("Disconnect", null, () -> presenter.disconnect(place)));
            addSaved(menu, place);
        }
        // --8<-- [end:share-menu]
        menu.addSeparator();
        menu.add(item("Properties…", null, () -> presenter.propertiesOf(dir)));
        return menu;
    }

    // --8<-- [start:place-menu]
    /**
     * A place in the places bar of the two-panel view: for drives Mount and Open, Unmount, Safely Remove and
     * Format, for network drives the share menu, for a server its shares; null for Home, File System and Trash.
     */
    JPopupMenu place(Place place) {
        JPopupMenu menu = new JPopupMenu();
        if (place.drive() != null) {
            JMenuItem open = item(place.needsMount() ? "Mount and Open" : "Open", null, () -> presenter.placeChosen(place));
            open.setFont(open.getFont().deriveFont(Font.BOLD));
            menu.add(open);
            if (place.needsMount()) menu.add(item("Mount", null, () -> presenter.mount(place, false)));
            else menu.add(item("Unmount", null, () -> presenter.unmount(place)));
            menu.addSeparator();
            addFormat(menu, place);
            menu.add(item(ejectText(place), null, () -> presenter.eject(place)));
            return menu;
        }
        if (place.kind() == Place.Kind.SERVER) return serverShares(place);
        if (place.kind() == Place.Kind.CONNECT || place.needsConnect()) return networkMenu(place.path(), place);
        if (place.kind() == Place.Kind.SHARE) {
            menu.add(item("Open", null, () -> presenter.placeChosen(place)));
            menu.add(item("Copy Network Address", null, () -> presenter.copyNetworkAddress(place.path(), null)));
            menu.addSeparator();
            menu.add(item("Disconnect", null, () -> presenter.disconnect(place)));
            addSaved(menu, place);
            return menu;
        }
        return null;
    }
    // --8<-- [end:place-menu]

    /**
     * A server in the places bar: its shares (connected ones open, the others connect and open), then the server's
     * own commands.
     */
    private JPopupMenu serverShares(Place server) {
        JPopupMenu menu = networkMenu(server.path(), server);
        int at = 0;
        List<Place> shares = presenter.sharesOf(server);
        for (Place share : shares) {
            JMenuItem open = item(share.name(), null, () -> presenter.placeChosen(share));
            open.setIcon(FileIcons.of(share.kind()));
            if (share.needsConnect()) open.setFont(open.getFont().deriveFont(Font.ITALIC));
            open.setToolTipText(share.needsConnect() ? "Connect and open" : "Open");
            menu.insert(open, at++);
        }
        if (shares.isEmpty()) {
            JMenuItem none = new JMenuItem(presenter.sharesRead(server) ? "No shares" : "Shares not read yet");
            none.setEnabled(false);
            menu.insert(none, at++);
        }
        menu.insert(item("Read Shares Again", null, () -> presenter.readShares(server)), at++);
        menu.insert(new JPopupMenu.Separator(), at);
        return menu;
    }

    /**
     * Network, a server, a share that is not connected and Connect to Server; null for a connected share, which
     * gets the folder menu with Disconnect.
     */
    private JPopupMenu networkMenu(Path dir, Place place) {
        JPopupMenu menu = new JPopupMenu();
        switch (place.kind()) {
            case NETWORK, CONNECT -> {
                JMenuItem connect = item("Connect to Server…", key(KeyEvent.VK_K, InputEvent.CTRL_DOWN_MASK), presenter::connectToServer);
                connect.setFont(connect.getFont().deriveFont(Font.BOLD));
                menu.add(connect);
                if (place.kind() == Place.Kind.NETWORK) menu.add(item("Refresh", key(KeyEvent.VK_R, InputEvent.CTRL_DOWN_MASK), presenter::refresh));
            }
            case SERVER -> {
                menu.add(item("Log In As…", null, () -> presenter.logInAs(place)));
                menu.addSeparator();
                menu.add(item("Copy Network Address", null, () -> presenter.copyNetworkAddress(dir, place)));
                addSaved(menu, place);
            }
            case SHARE -> {
                if (!place.isVirtual()) return null;
                JMenuItem open = item("Connect and Open", null, () -> presenter.connect(place, true));
                open.setFont(open.getFont().deriveFont(Font.BOLD));
                menu.add(open);
                menu.add(item("Connect", null, () -> presenter.connect(place, false)));
                menu.add(item("Log In As…", null, () -> presenter.logInAs(place)));
                menu.addSeparator();
                menu.add(item("Copy Network Address", null, () -> presenter.copyNetworkAddress(dir, place)));
                addSaved(menu, place);
            }
            default -> {
                return null;
            }
        }
        return menu;
    }

    /** Forget Password and Remove from Network, for what Files keeps. */
    private void addSaved(JPopupMenu menu, Place place) {
        if (!presenter.isSaved(place)) return;
        menu.addSeparator();
        if (place.address() != null && !place.address().user().isEmpty() || place.kind() == Place.Kind.SHARE) {
            menu.add(item("Forget Password", null, () -> presenter.forgetPassword(place)));
        }
        menu.add(item("Remove from Network…", null, () -> presenter.removeFromNetwork(place)));
    }

    /** Format… opens Disks (amadeos-disks) for the whole drive; not for discs, nor without Disks. */
    private void addFormat(JPopupMenu menu, Place place) {
        if (presenter.canFormat(place)) menu.add(item("Format…", null, () -> presenter.format(place)));
    }

    /** Discs come out of the tray; USB drives are switched off so they can be pulled out. */
    private static String ejectText(Place place) {
        return place.drive().optical() ? "Eject" : "Safely Remove";
    }

    private void addClipboard(JPopupMenu menu, boolean canCut) {
        menu.add(enabled(item("Cut", key(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK), presenter::cutFiles), canCut));
        menu.add(item("Copy", key(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK), presenter::copyFiles));
    }

    private boolean hasFiles() {
        ClipboardFiles files = window.clipboardFiles();
        return files != null && !files.paths().isEmpty();
    }

    private static JMenuItem enabled(JMenuItem item, boolean enabled) {
        item.setEnabled(enabled);
        return item;
    }

    private static KeyStroke key(int code, int modifiers) {
        return KeyStroke.getKeyStroke(code, modifiers);
    }

    /** The accelerator is only shown here; the keys belong to the menu bar and the window. */
    private static JMenuItem item(String text, KeyStroke accelerator, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        if (accelerator != null) item.setAccelerator(accelerator);
        item.addActionListener(e -> action.run());
        return item;
    }
}
