package eu.amadeos.apps.files.ui.main;

import com.google.inject.Inject;
import eu.amadeos.commons.desktop.DesktopLauncher;
import eu.amadeos.commons.desktop.PasswordStore;
import eu.amadeos.commons.swing.EdtExecutor;
import eu.amadeos.apps.files.domain.ClipboardFiles;
import eu.amadeos.apps.files.domain.Credentials;
import eu.amadeos.apps.files.domain.DiscoveredServer;
import eu.amadeos.apps.files.domain.Drive;
import eu.amadeos.apps.files.domain.DropMode;
import eu.amadeos.apps.files.domain.FileEntry;
import eu.amadeos.apps.files.domain.FilePreferences;
import eu.amadeos.apps.files.domain.NetworkAddress;
import eu.amadeos.apps.files.domain.NetworkMount;
import eu.amadeos.apps.files.domain.Place;
import eu.amadeos.apps.files.domain.Progress;
import eu.amadeos.apps.files.domain.Resolution;
import eu.amadeos.apps.files.domain.SavedLocation;
import eu.amadeos.apps.files.domain.Side;
import eu.amadeos.apps.files.domain.SortKey;
import eu.amadeos.apps.files.domain.SortOrder;
import eu.amadeos.apps.files.domain.ViewMode;
import eu.amadeos.apps.files.repository.NetworkRepository;
import eu.amadeos.apps.files.repository.PreferencesRepository;
import eu.amadeos.apps.files.service.ArchiveService;
import eu.amadeos.apps.files.service.DriveService;
import eu.amadeos.apps.files.service.NeedsRepairException;
import eu.amadeos.apps.files.service.FileOperationException;
import eu.amadeos.apps.files.service.FileOperations;
import eu.amadeos.apps.files.service.FileOperations.Summary;
import eu.amadeos.apps.files.service.FileSystemService;
import eu.amadeos.apps.files.service.Formats;
import eu.amadeos.apps.files.service.NetworkAutostart;
import eu.amadeos.apps.files.service.NetworkLoginException;
import eu.amadeos.apps.files.service.NetworkPlaces;
import eu.amadeos.apps.files.service.NetworkService;
import eu.amadeos.apps.files.service.Opener;
import eu.amadeos.apps.files.service.OperationCancelledException;
import eu.amadeos.apps.files.service.OperationListener;
import eu.amadeos.apps.files.service.PathCompletion;
import eu.amadeos.apps.files.service.TrashService;
import eu.amadeos.apps.files.service.TrashUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Behaviour of the File Manager. Runs on the EDT; reading folders and file operations go to the
 * background executor and come back to the EDT. A folder listing that arrives after the user moved
 * on is dropped.
 *
 * <p>In the tree view the left panel shows the contents of the folder chosen in the tree, and the
 * right panel waits in the background for the two-panel view. While the tree has the keyboard focus,
 * the commands work on the folder chosen in it instead of the lines of the panel.
 */
public final class MainPresenter {
    private static final Logger LOG = LoggerFactory.getLogger(MainPresenter.class);

    private final MainView view;
    private final FileSystemService fileSystem;
    private final FileOperations operations;
    private final TrashService trash;
    private final ArchiveService archives;
    private final DriveService drives;
    private final Opener opener;
    private final PreferencesRepository preferencesRepository;
    private final ExecutorService executor;
    private final Executor edt;
    private final Path home;
    private final NetworkService network;
    private final NetworkRepository networkRepository;
    private final PasswordStore passwords;
    private final NetworkAutostart autostart;

    private final Map<Side, PanelState> panels = new EnumMap<>(Side.class);
    private Side active = Side.LEFT;
    private FilePreferences preferences = FilePreferences.DEFAULTS;
    private List<Place> places = List.of();
    /** What the places bar shows now. */
    private List<Place> lastPlacesBar;
    /** The folder chosen in the tree while the tree has the keyboard focus; null otherwise. */
    private Path treeTarget;
    private boolean busy;
    /** Runs on the EDT after the next long operation, once the panels are read again. */
    private Runnable afterOperation;
    /** Devices seen in the last look at the drives; null before the first look. */
    private Set<String> knownDevices;
    /** Devices being mounted, unmounted or ejected right now. */
    private final Set<String> changingDrives = new HashSet<>();
    /** Devices the user unmounted: not mounted again on their own while they stay plugged in. */
    private final Set<String> unmountedByUser = new HashSet<>();

    /** Servers and shares the user keeps or logged in to, and the recent addresses. */
    private NetworkRepository.Data networkData = NetworkRepository.Data.EMPTY;
    private List<DiscoveredServer> discovered = List.of();
    private long lastDiscovery = Long.MIN_VALUE;
    private boolean discovering;
    /** The shares of each SMB server read so far, by the server's key. */
    private final Map<String, List<String>> shareLists = new HashMap<>();
    private NetworkPlaces.Tree networkTree = NetworkPlaces.Tree.EMPTY;
    /** Shares and servers being connected or read right now, by key. */
    private final Set<String> connecting = new HashSet<>();
    /** Passwords given without "Remember": kept while Files runs. */
    private final Map<String, String> sessionPasswords = new HashMap<>();

    /** What one panel shows. */
    private static final class PanelState {
        Path dir;
        List<FileEntry> entries = List.of();
        SortOrder sort = SortOrder.DEFAULT;
        List<FileEntry> selected = List.of();
        FileEntry current;
        long free = -1;
        int generation;
        /** The folder is the {@code files} folder of a trash. */
        boolean inTrash;
        /** Folders shown before, newest first, for Back; and those left with Back, for Forward. */
        Deque<Path> back = new ArrayDeque<>();
        Deque<Path> forward = new ArrayDeque<>();
    }

    /** Back remembers this many folders per panel. */
    static final int HISTORY_SIZE = 50;

    private record Listing(List<FileEntry> entries, long free, boolean inTrash) {
    }

    /** The argument that opens the trash, as the front panel's Trash Can passes it. */
    static final String TRASH_ARGUMENT = "trash:";

    @Inject
    public MainPresenter(MainView view, FileSystemService fileSystem, FileOperations operations, TrashService trash,
                         ArchiveService archives, DriveService drives, Opener opener,
                         PreferencesRepository preferencesRepository, NetworkService network,
                         NetworkRepository networkRepository, PasswordStore passwords, NetworkAutostart autostart,
                         ExecutorService executor, EdtExecutor edt) {
        this(view, fileSystem, operations, trash, archives, drives, opener, preferencesRepository, network,
                networkRepository, passwords, autostart, executor, edt, Path.of(System.getProperty("user.home")));
    }

    MainPresenter(MainView view, FileSystemService fileSystem, FileOperations operations, TrashService trash,
                  ArchiveService archives, DriveService drives, Opener opener,
                  PreferencesRepository preferencesRepository, NetworkService network,
                  NetworkRepository networkRepository, PasswordStore passwords, NetworkAutostart autostart,
                  ExecutorService executor, Executor edt, Path home) {
        this.view = view;
        this.fileSystem = fileSystem;
        this.operations = operations;
        this.trash = trash;
        this.archives = archives;
        this.drives = drives;
        this.opener = opener;
        this.preferencesRepository = preferencesRepository;
        this.executor = executor;
        this.edt = edt;
        this.home = home;
        this.network = network;
        this.networkRepository = networkRepository;
        this.passwords = passwords;
        this.autostart = autostart;
        for (Side side : Side.values()) panels.put(side, new PanelState());
    }

    // ---- start and exit -------------------------------------------------------------------------

    /**
     * @param arguments folders (or files, whose folder is shown with the file selected) for the left and
     *                  right panel, as passed by the desktop entry; {@code trash:} is the home trash
     */
    public void start(List<String> arguments) {
        try {
            preferences = preferencesRepository.load();
        } catch (RuntimeException e) {
            LOG.warn("Cannot read the preferences", e);
        }
        view.setShowHidden(preferences.showHidden());
        view.setTwoPanels(preferences.twoPanels());
        view.setViewMode(preferences.viewMode());
        view.setActive(active);
        try {
            networkData = networkRepository.load();
        } catch (RuntimeException e) {
            LOG.warn("Cannot read the network servers", e);
        }
        refreshPlaces();
        for (Side side : Side.values()) {
            int index = side.ordinal();
            Path start = null;
            String focus = null;
            if (arguments.size() > index && arguments.get(index).strip().startsWith(TRASH_ARGUMENT)) {
                try {
                    start = trash.ensureHomeTrash();
                } catch (TrashUnavailableException e) {
                    view.showError(e.getMessage());
                }
            } else if (arguments.size() > index) {
                Path argument = toPath(arguments.get(index), home);
                if (argument != null && Files.isDirectory(argument)) {
                    start = argument;
                } else if (argument != null && Files.exists(argument) && argument.getParent() != null) {
                    start = argument.getParent();
                    focus = argument.getFileName().toString();
                }
            }
            if (start == null) {
                Path remembered = preferences.dir(side);
                start = remembered != null && Files.isDirectory(remembered) ? remembered : home;
            }
            load(side, start, focus);
        }
    }

    public void exit() {
        if (busy && !view.confirm("Quit", "A file operation is still running. Quit anyway?")) return;
        try {
            preferencesRepository.save(preferences.withDirs(panels.get(Side.LEFT).dir, panels.get(Side.RIGHT).dir));
        } catch (RuntimeException e) {
            LOG.warn("Cannot save the preferences", e);
        }
        view.dispose();
        executor.shutdownNow();
    }

    // ---- panels ---------------------------------------------------------------------------------

    public void panelActivated(Side side) {
        treeTarget = null;
        if (side == active) return;
        active = side;
        view.setActive(side);
    }

    /** The cursor or the marked lines of a panel changed. */
    public void selectionChanged(Side side, List<FileEntry> selected, FileEntry current) {
        PanelState panel = panels.get(side);
        panel.selected = List.copyOf(selected);
        panel.current = current;
        updateStatus(side);
    }

    /** Enter or double-click on a line. */
    public void open(Side side, FileEntry entry) {
        if (entry == null) return;
        if (entry.isParent()) {
            up(side);
        } else if (entry.isDirectory()) {
            load(side, entry.path(), null);
        } else if (entry.kind() == FileEntry.Kind.FILE) {
            openFile(entry);
        } else {
            view.setStatus(entry.name() + " cannot be opened.");
        }
    }

    public void up(Side side) {
        PanelState panel = panels.get(side);
        if (panel.dir == null || panel.dir.getParent() == null) return;
        // Above the trash lie its files and info folders, which are not for browsing.
        if (panel.inTrash) {
            load(side, home, null);
            return;
        }
        load(side, panel.dir.getParent(), panel.dir.getFileName().toString());
    }

    public void navigate(Side side, Path dir) {
        load(side, dir, null);
    }

    // --8<-- [start:history]
    /** Back: the folder shown before in the active panel. */
    public void back() {
        PanelState panel = panels.get(active);
        if (panel.back.isEmpty() || panel.dir == null) return;
        Path target = panel.back.pop();
        panel.forward.push(panel.dir);
        load(active, target, childName(target, panel.dir), false);
    }

    /** Forward: the folder left with Back. */
    public void forward() {
        PanelState panel = panels.get(active);
        if (panel.forward.isEmpty() || panel.dir == null) return;
        Path target = panel.forward.pop();
        panel.back.push(panel.dir);
        load(active, target, childName(target, panel.dir), false);
    }
    // --8<-- [end:history]

    /** Back from a sub-folder puts the cursor on the folder that leads to it. */
    private static String childName(Path target, Path from) {
        if (from == null || !from.startsWith(target) || from.equals(target)) return null;
        return target.relativize(from).getName(0).toString();
    }

    private void updateNavigation(Side side) {
        PanelState panel = panels.get(side);
        view.setNavigation(side, !panel.back.isEmpty(), !panel.forward.isEmpty(),
                panel.dir != null && panel.dir.getParent() != null);
    }

    public void sortBy(Side side, SortKey key) {
        PanelState panel = panels.get(side);
        panel.sort = panel.sort.toggle(key);
        panel.entries = panel.entries.stream().sorted(panel.sort.comparator()).toList();
        show(side, panel.current == null ? null : panel.current.name());
    }

    public void refresh() {
        for (Side side : Side.values()) reload(side);
        view.refreshFolders();
        refreshPlaces();
        discover(true);
    }

    /** The panel's lines; the tree view leaves out the parent line, as the tree leads up. */
    private void show(Side side, String focusName) {
        PanelState panel = panels.get(side);
        List<FileEntry> lines = treeView() && side == Side.LEFT
                ? panel.entries.stream().filter(e -> !e.isParent()).toList() : panel.entries;
        view.showDirectory(side, panel.dir, lines, panel.sort, focusName);
    }

    private boolean treeView() {
        return preferences.viewMode() == ViewMode.TREE;
    }

    private void reload(Side side) {
        PanelState panel = panels.get(side);
        if (panel.dir != null) load(side, panel.dir, panel.current == null ? null : panel.current.name());
    }

    // --8<-- [start:load]
    private void load(Side side, Path dir, String focusName) {
        load(side, dir, focusName, true);
    }

    /** {@code remember}: the folder shown so far goes on the Back list. */
    private void load(Side side, Path dir, String focusName, boolean remember) {
        PanelState panel = panels.get(side);
        int generation = ++panel.generation;
        Path folder = dir.toAbsolutePath().normalize();
        boolean showHidden = preferences.showHidden();
        async(() -> {
            // The trash shows everything that is in it, with where it came from; no parent line.
            boolean inTrash = trash.isTrashFiles(folder);
            // A fresh user has no trash yet; the tree and the path bar open it like Go → Trash does.
            if (trash.isHomeTrashFiles(folder)) trash.ensureHomeTrash();
            List<FileEntry> entries = fileSystem.list(folder, showHidden || inTrash);
            if (inTrash) {
                entries = entries.stream().filter(e -> !e.isParent()).map(e -> e.withTrash(trash.info(e.path()))).toList();
            }
            return new Listing(entries, fileSystem.freeSpace(folder), inTrash);
        }, listing -> {
            if (generation != panel.generation) return;
            if (remember && panel.dir != null && !panel.dir.equals(folder)) {
                panel.back.push(panel.dir);
                while (panel.back.size() > HISTORY_SIZE) panel.back.removeLast();
                panel.forward.clear();
            }
            panel.dir = folder;
            panel.inTrash = listing.inTrash();
            panel.entries = listing.entries().stream().sorted(panel.sort.comparator()).toList();
            panel.free = listing.free();
            panel.selected = List.of();
            panel.current = null;
            view.setTrashView(side, panel.inTrash);
            show(side, focusName);
            updateStatus(side);
            updateNavigation(side);
        }, error -> {
            if (generation != panel.generation) return;
            if (panel.dir != null && !Files.exists(folder)) {
                // The folder was trashed, renamed or unmounted while shown: its nearest existing parent.
                Path fallback = existingParent(folder);
                if (fallback != null) {
                    load(side, fallback, null);
                    return;
                }
            }
            view.showError(error);
            if (panel.dir == null) {
                // The start folder is gone: fall back to an existing parent or the home folder.
                Path fallback = existingParent(folder);
                if (fallback != null && !fallback.equals(folder)) load(side, fallback, null);
            }
        });
    }
    // --8<-- [end:load]

    private Path existingParent(Path dir) {
        for (Path p = dir.getParent(); p != null; p = p.getParent()) {
            if (Files.isDirectory(p)) return p;
        }
        return Files.isDirectory(home) ? home : null;
    }

    private void updateStatus(Side side) {
        PanelState panel = panels.get(side);
        view.setPanelStatus(side, statusText(panel));
    }

    private static String statusText(PanelState panel) {
        List<FileEntry> items = panel.entries.stream().filter(e -> !e.isParent()).toList();
        List<FileEntry> selected = panel.selected.stream().filter(e -> !e.isParent()).toList();
        String text;
        if (selected.size() > 1) {
            long bytes = selected.stream().mapToLong(FileEntry::size).sum();
            text = selected.size() + " of " + items.size() + " selected, " + Formats.size(bytes);
        } else if (panel.current != null && !panel.current.isParent()) {
            FileEntry e = panel.current;
            text = e.isDirectory() ? e.name() + "/" : e.name() + ", " + Formats.size(e.size());
            if (e.trash() != null) text += ", from " + e.trash().originalFolder();
        } else if (panel.inTrash && items.isEmpty()) {
            text = "The trash is empty.";
        } else {
            text = Formats.count(items.size(), "item");
        }
        return panel.free >= 0 ? text + " · " + Formats.size(panel.free) + " free" : text;
    }

    // ---- opening --------------------------------------------------------------------------------

    /** F3: opens the file with its default application, or changes into a folder. */
    public void view() {
        FileEntry entry = focused();
        if (entry != null && entry.isDirectory()) open(active, entry);
        else if (entry != null) openFile(entry);
    }

    /** F4: opens the file in the Text Editor. */
    public void edit() {
        FileEntry entry = focused();
        if (entry == null || entry.kind() != FileEntry.Kind.FILE) {
            view.setStatus("Select a file to edit.");
            return;
        }
        async(() -> {
            opener.edit(entry.path());
            return null;
        }, ignored -> view.setStatus("Opened " + entry.name() + " in the Text Editor."), view::showError);
    }

    private void openFile(FileEntry entry) {
        // amadeOS has no archive program: opening an archive unpacks it next to itself.
        if (ArchiveService.isArchive(entry.name())) {
            extract(List.of(entry.path()), null);
            return;
        }
        if (canRunProgram(entry) && !view.confirm("Open", entry.name() + " can run a program.\nOpen it anyway?")) {
            return;
        }
        async(() -> {
            opener.open(entry.path());
            return null;
        }, ignored -> view.setStatus("Opened " + entry.name() + "."), view::showError);
    }

    // --8<-- [start:can-run]
    /** Executables and launchers (.desktop, .sh, .jar, …) are not opened without asking. */
    static boolean canRunProgram(FileEntry entry) {
        return entry.executable() || (entry.name().lastIndexOf('.') > 0 && DesktopLauncher.isRisky(entry.name()));
    }
    // --8<-- [end:can-run]

    // ---- file operations ------------------------------------------------------------------------

    /** F5. */
    public void copy() {
        transfer(false);
    }

    /** F6. */
    public void move() {
        transfer(true);
    }

    private void transfer(boolean move) {
        List<FileEntry> items = targets(active);
        if (items.isEmpty()) {
            view.setStatus("Nothing selected.");
            return;
        }
        if (move && refusePlaces(items)) return;
        PanelState source = panels.get(active);
        Path suggestion = !treeView() && preferences.twoPanels() ? panels.get(active.other()).dir : source.dir;
        String verb = move ? "Move" : "Copy";
        String answer = view.askText(verb, verb + " " + describe(items) + " to:",
                suggestion == null ? "" : suggestion.toString());
        if (answer == null) return;
        Path target = toPath(answer, source.dir);
        if (target == null) {
            view.showError("\"" + answer + "\" is not a valid folder.");
            return;
        }
        transferPaths(items.stream().map(FileEntry::path).toList(), target, move, () -> {
        });
    }

    private void transferPaths(List<Path> paths, Path target, boolean move, Runnable afterwards) {
        runOperation(move ? "Moving" : "Copying",
                listener -> move ? operations.move(paths, target, listener) : operations.copy(paths, target, listener),
                summary -> {
                    afterwards.run();
                    return (move ? "Moved " : "Copied ") + Formats.count(summary.done(), "file") + " to " + target
                            + (summary.skipped() > 0 ? ", skipped " + summary.skipped() : "") + ".";
                });
    }

    // ---- archives -------------------------------------------------------------------------------

    // --8<-- [start:extract]
    /** Extract Here: each marked archive into its own folder. */
    public void extractHere() {
        List<Path> chosen = archivesIn(targets(active));
        if (chosen.isEmpty()) {
            view.setStatus("Select a zip, tar or 7z archive to extract.");
            return;
        }
        extract(chosen, null);
    }

    /** Extract To…: the marked archives into a folder the user types. */
    public void extractTo() {
        List<Path> chosen = archivesIn(targets(active));
        if (chosen.isEmpty()) {
            view.setStatus("Select a zip, tar or 7z archive to extract.");
            return;
        }
        Path base = panels.get(active).dir;
        String answer = view.askText("Extract", "Extract " + describePaths(chosen) + " to:",
                base == null ? "" : base.toString());
        if (answer == null) return;
        Path target = toPath(answer, base);
        if (target == null || !Files.isDirectory(target)) {
            view.showError("\"" + answer + "\" is not a folder.");
            return;
        }
        extract(chosen, target);
    }

    /** @param target the folder to unpack into, null for the folder of each archive */
    private void extract(List<Path> chosen, Path target) {
        if (chosen.stream().anyMatch(p -> p.getParent() != null && trash.isTrashFiles(p.getParent()))) {
            view.setStatus("Archives in the trash cannot be extracted; restore them first.");
            return;
        }
        AtomicReference<Path> last = new AtomicReference<>();
        Side side = active;
        afterOperation = () -> showResult(side, last.get());
        runOperation("Extracting", listener -> {
            int files = 0;
            int skipped = 0;
            for (Path archive : chosen) {
                ArchiveService.Result result = archives.extract(archive,
                        target != null ? target : archive.getParent(), listener);
                if (result.result() != null) last.set(result.result());
                files += result.files();
                skipped += result.skipped();
            }
            return new Summary(files, skipped);
        }, summary -> "Extracted " + Formats.count(summary.done(), "file")
                + (last.get() != null ? " to " + last.get().getFileName() : "")
                + (summary.skipped() > 0 ? ", left out " + summary.skipped() + " unsafe or special entries" : "") + ".");
    }
    // --8<-- [end:extract]

    // --8<-- [start:compress]
    /** Compress…: the marked files and folders into a new archive next to them. */
    public void compress() {
        List<FileEntry> items = targets(active);
        if (items.isEmpty()) {
            view.setStatus("Nothing selected.");
            return;
        }
        if (items.stream().anyMatch(e -> e.path().getParent() == null || trash.isTrashFiles(e.path()))) {
            view.setStatus(placeName(items.getFirst().path()) + " cannot be compressed.");
            return;
        }
        Path dir = items.getFirst().path().getParent();
        if (dir == null || trash.isTrashFiles(dir)) {
            view.setStatus("Files in the trash cannot be compressed.");
            return;
        }
        // Into the folder of the items; a USB stick's own top folder is no place for it, so home.
        if (!Files.isWritable(dir)) dir = home;
        String suggestion = items.size() == 1 ? ArchiveService.baseName(items.getFirst().name())
                : dir.getFileName() == null ? "Archive" : dir.getFileName().toString();
        ArchiveChoice choice = view.askArchive("Compress " + describe(items) + " into:", suggestion);
        if (choice == null) return;
        List<Path> paths = items.stream().map(FileEntry::path).toList();
        Path targetDir = dir;
        AtomicReference<Path> created = new AtomicReference<>();
        Side side = active;
        afterOperation = () -> showResult(side, created.get());
        runOperation("Compressing", listener -> {
            ArchiveService.Result result = archives.compress(paths, targetDir, choice.name(), choice.format(), listener);
            created.set(result.result());
            return new Summary(result.files(), result.skipped());
        }, summary -> "Created " + created.get().getFileName() + " with " + Formats.count(summary.done(), "file")
                + (summary.skipped() > 0 ? ", left out " + summary.skipped() + " special files" : "") + ".");
    }
    // --8<-- [end:compress]

    /** Puts the cursor on a new archive or extracted folder if the panel shows its folder. */
    private void showResult(Side side, Path result) {
        if (result == null || result.getParent() == null) return;
        PanelState panel = panels.get(side);
        if (result.getParent().equals(panel.dir)) load(side, panel.dir, result.getFileName().toString());
    }

    private static List<Path> archivesIn(List<FileEntry> items) {
        return items.stream().filter(e -> e.kind() == FileEntry.Kind.FILE && ArchiveService.isArchive(e.name()))
                .map(FileEntry::path).toList();
    }

    /** F7: in the folder the panel shows, or the folder chosen in the tree. */
    public void newFolder() {
        create(here(), true);
    }

    /** Shift+F4: an empty file, in the folder the panel shows, or the folder chosen in the tree. */
    public void newFile() {
        create(here(), false);
    }

    /** New Folder… on a folder line: inside that folder. */
    public void newFolderIn(Path dir) {
        create(dir, true);
    }

    /** New File… on a folder line: inside that folder. */
    public void newFileIn(Path dir) {
        create(dir, false);
    }

    private Path here() {
        return treeTarget != null ? treeTarget : panels.get(active).dir;
    }

    /** Asks for the name; a new folder or file the panel shows gets the cursor. */
    private void create(Path parent, boolean folder) {
        if (parent == null) return;
        String what = folder ? "folder" : "file";
        if (trash.isTrashFiles(parent)) {
            view.setStatus("New " + what + "s cannot be made in the trash.");
            return;
        }
        String name = view.askText(folder ? "New Folder" : "New File", "Name of the new " + what + " in " + parent + ":", "");
        if (name == null) return;
        Side side = active;
        PanelState panel = panels.get(side);
        async(() -> folder ? fileSystem.createDirectory(parent, name) : fileSystem.createFile(parent, name), created -> {
            view.setStatus("Created " + created.getFileName() + (parent.equals(panel.dir) ? "." : " in " + parent + "."));
            if (parent.equals(panel.dir)) load(side, panel.dir, created.getFileName().toString());
            reloadOtherIfSame(side);
            if (folder) view.refreshFolders();
        }, view::showError);
    }

    /** Open Terminal Here: the Terminal in the folder, or in the folder the panel shows. */
    public void openTerminal(Path dir) {
        Path target = dir != null ? dir : here();
        if (target == null) return;
        async(() -> {
            opener.openTerminal(target);
            return null;
        }, ignored -> view.setStatus("Opened a terminal in " + target + "."), view::showError);
    }

    /** Open in New Window: a second Files window on the folder. */
    public void openInNewWindow(Path dir) {
        if (dir == null) return;
        async(() -> {
            opener.openFilesWindow(dir);
            return null;
        }, ignored -> view.setStatus("Opened " + dir + " in a new window."), view::showError);
    }

    /** F2 / Shift+F6. */
    public void rename() {
        PanelState panel = panels.get(active);
        FileEntry entry = focused();
        if (entry == null || entry.isParent()) {
            view.setStatus("Select a file to rename.");
            return;
        }
        if (refusePlaces(List.of(entry))) return;
        String name = view.askText("Rename", "New name for " + entry.name() + ":", entry.name());
        if (name == null || name.equals(entry.name())) return;
        Side side = active;
        async(() -> fileSystem.rename(entry.path(), name), renamed -> {
            view.setStatus("Renamed " + entry.name() + " to " + renamed.getFileName() + ".");
            // A renamed folder that is shown, or chosen in the tree, is followed to its new name.
            if (treeTarget != null && treeTarget.startsWith(entry.path())) {
                treeTarget = renamed.resolve(entry.path().relativize(treeTarget));
            }
            for (Side s : Side.values()) {
                PanelState p = panels.get(s);
                if (s != side && p.dir != null && p.dir.startsWith(entry.path())) {
                    load(s, renamed.resolve(entry.path().relativize(p.dir)), null);
                }
            }
            Path dir = panel.dir.startsWith(entry.path()) ? renamed.resolve(entry.path().relativize(panel.dir)) : panel.dir;
            load(side, dir, renamed.getFileName().toString());
            reloadOtherIfSame(side);
            view.refreshFolders();
        }, view::showError);
    }

    /** F8 / Delete: to the trash, without asking, as it can be undone. In the trash: for good, after asking. */
    public void moveToTrash() {
        if (panels.get(active).inTrash && treeTarget == null) {
            deletePermanently();
            return;
        }
        List<FileEntry> items = targets(active);
        if (items.isEmpty()) {
            view.setStatus("Nothing selected.");
            return;
        }
        if (refusePlaces(items)) return;
        trashPaths(items.stream().map(FileEntry::path).toList());
    }

    private void trashPaths(List<Path> paths) {
        if (paths.stream().anyMatch(p -> trash.isTrashFiles(p.getParent() == null ? p : p.getParent()))) {
            view.setStatus("Files in the trash are deleted with Delete Permanently.");
            return;
        }
        if (treeTarget != null && paths.stream().anyMatch(treeTarget::startsWith)) treeTarget = null;
        List<Path> remaining = new ArrayList<>(paths);
        async(() -> {
            try {
                for (Path path : paths) {
                    trash.trash(path);
                    remaining.remove(path);
                }
                return null;
            } catch (TrashUnavailableException e) {
                return e.getMessage();
            }
        }, unavailable -> {
            int trashed = paths.size() - remaining.size();
            if (trashed > 0) view.setStatus("Moved " + Formats.count(trashed, "item") + " to the trash.");
            refresh();
            if (unavailable != null && view.confirm("Delete Permanently", unavailable + "\n\nDelete "
                    + describePaths(remaining) + " permanently instead? This cannot be undone.")) {
                deleteNow(remaining);
            }
        }, error -> {
            view.showError(error);
            refresh();
        });
    }

    /** Shift+F8 / Shift+Delete. */
    public void deletePermanently() {
        List<FileEntry> items = targets(active);
        if (items.isEmpty()) {
            view.setStatus("Nothing selected.");
            return;
        }
        if (refusePlaces(items)) return;
        if (!view.confirm("Delete Permanently", "Delete " + describe(items)
                + " permanently? This cannot be undone.")) {
            return;
        }
        deleteNow(items.stream().map(FileEntry::path).toList());
    }

    private void deleteNow(List<Path> paths) {
        boolean inTrash = panels.get(active).inTrash;
        runOperation("Deleting", listener -> {
            Summary summary = operations.delete(paths, listener);
            if (inTrash) trash.forget(paths);
            return summary;
        }, summary -> "Deleted " + Formats.count(summary.done(), "file") + ".");
    }

    // ---- the trash ------------------------------------------------------------------------------

    /** Puts the marked trashed files back where they came from. */
    public void restore() {
        PanelState panel = panels.get(active);
        if (!panel.inTrash) {
            view.setStatus("Restore works in the trash (Go → Trash).");
            return;
        }
        List<FileEntry> items = targets(active);
        if (items.isEmpty()) {
            view.setStatus("Nothing selected.");
            return;
        }
        List<Path> paths = items.stream().map(FileEntry::path).toList();
        List<Path> restored = new ArrayList<>();
        async(() -> {
            try {
                for (Path path : paths) restored.add(trash.restore(path));
                return null;
            } catch (FileOperationException e) {
                return e.getMessage();
            }
        }, error -> {
            if (restored.size() == 1) view.setStatus("Restored " + restored.getFirst() + ".");
            else if (!restored.isEmpty()) view.setStatus("Restored " + Formats.count(restored.size(), "item") + ".");
            refresh();
            if (error != null) view.showError(error);
        }, error -> {
            view.showError(error);
            refresh();
        });
    }

    /** Deletes everything in the trash shown in the active panel, or in the home trash, after asking. */
    public void emptyTrash() {
        PanelState panel = panels.get(active);
        Path files;
        List<Path> paths;
        if (panel.inTrash) {
            files = panel.dir;
            paths = panel.entries.stream().map(FileEntry::path).toList();
        } else {
            try {
                files = trash.ensureHomeTrash();
                paths = fileSystem.list(files, true).stream().filter(e -> !e.isParent()).map(FileEntry::path).toList();
            } catch (FileOperationException e) {
                view.showError(e.getMessage());
                return;
            }
        }
        if (paths.isEmpty()) {
            view.setStatus("The trash is empty.");
            return;
        }
        if (!view.confirm("Empty Trash", "Delete " + Formats.count(paths.size(), "item")
                + " in the trash permanently? This cannot be undone.")) {
            return;
        }
        Path trashFiles = files;
        runOperation("Emptying the trash", listener -> {
            Summary summary = operations.delete(paths, listener);
            trash.clearInfo(trashFiles);
            return summary;
        }, summary -> "Emptied the trash: deleted " + Formats.count(summary.done(), "file") + ".");
    }

    // --8<-- [start:targets]
    /**
     * The folder chosen in the tree while the tree has the focus; otherwise the marked lines, or the
     * line under the cursor; never the parent entry.
     */
    private List<FileEntry> targets(Side side) {
        if (treeTarget != null) return List.of(fileSystem.describe(treeTarget));
        PanelState panel = panels.get(side);
        List<FileEntry> marked = panel.selected.stream().filter(e -> !e.isParent()).toList();
        if (!marked.isEmpty()) return marked;
        return panel.current != null && !panel.current.isParent() ? List.of(panel.current) : List.of();
    }
    // --8<-- [end:targets]

    /** The folder chosen in the tree while the tree has the focus, otherwise the line under the cursor. */
    private FileEntry focused() {
        return treeTarget != null ? fileSystem.describe(treeTarget) : panels.get(active).current;
    }

    /** Home, the trash, the file system and mounted media stay where they are. */
    private boolean refusePlaces(List<FileEntry> items) {
        for (FileEntry item : items) {
            if (isPlace(item.path())) {
                view.setStatus(placeName(item.path()) + " cannot be moved, renamed or deleted.");
                return true;
            }
        }
        return false;
    }

    private boolean isPlace(Path path) {
        return path.getParent() == null || places.stream().anyMatch(p -> p.path().equals(path))
                || networkTree.mounts().stream().anyMatch(m -> m.root().equals(path));
    }

    private String placeName(Path path) {
        String share = networkTree.folderNames().get(path);
        if (share != null) return share;
        return places.stream().filter(p -> p.path().equals(path)).map(Place::name).findFirst()
                .orElse(path.getFileName() == null ? path.toString() : path.getFileName().toString());
    }

    private static String describe(List<FileEntry> items) {
        return items.size() == 1 ? "\"" + items.getFirst().name() + "\"" : Formats.count(items.size(), "item");
    }

    private static String describePaths(List<Path> paths) {
        return paths.size() == 1 ? "\"" + paths.getFirst().getFileName() + "\"" : Formats.count(paths.size(), "item");
    }

    private void reloadOtherIfSame(Side side) {
        PanelState panel = panels.get(side);
        PanelState other = panels.get(side.other());
        if (other.dir != null && other.dir.equals(panel.dir)) reload(side.other());
    }

    // --8<-- [start:run-operation]
    /**
     * Runs a long operation with a progress dialog. Only one runs at a time; afterwards both panels are
     * read again.
     */
    private void runOperation(String title, Function<OperationListener, Summary> work, Function<Summary, String> done) {
        if (busy) {
            afterOperation = null;
            view.showError("Another file operation is still running.");
            return;
        }
        busy = true;
        AtomicBoolean cancelled = new AtomicBoolean();
        ProgressView progress = view.showProgress(title, () -> cancelled.set(true));
        OperationListener listener = new OperationListener() {
            private Resolution forAll;

            @Override
            public void progress(Progress p) {
                edt.execute(() -> progress.update(p));
            }

            @Override
            public Resolution conflict(Path source, Path target) {
                if (forAll != null) return forAll;
                ConflictChoice choice = onEdtAndWait(() -> view.askConflict(fileSystem.describe(source),
                        fileSystem.describe(target)));
                if (choice == null) return Resolution.CANCEL;
                if (choice.all()) forAll = choice.resolution();
                return choice.resolution();
            }

            @Override
            public boolean isCancelled() {
                return cancelled.get();
            }
        };
        executor.execute(() -> {
            String message;
            String error = null;
            try {
                message = done.apply(work.apply(listener));
            } catch (OperationCancelledException e) {
                message = title + " cancelled.";
            } catch (FileOperationException e) {
                message = null;
                error = e.getMessage();
            } catch (RuntimeException e) {
                LOG.error("{} failed", title, e);
                message = null;
                error = title + " failed: " + e;
            }
            String finalMessage = message;
            String finalError = error;
            edt.execute(() -> {
                busy = false;
                progress.close();
                if (finalError != null) view.showError(finalError);
                else view.setStatus(finalMessage);
                refresh();
                Runnable after = afterOperation;
                afterOperation = null;
                if (after != null && finalError == null) after.run();
            });
        });
    }

    private <T> T onEdtAndWait(Supplier<T> question) {
        return CompletableFuture.supplyAsync(question, edt).join();
    }
    // --8<-- [end:run-operation]

    // ---- navigation and view --------------------------------------------------------------------

    public void goHome() {
        load(active, home, null);
    }

    public void goTrash() {
        try {
            load(active, trash.ensureHomeTrash(), null);
        } catch (TrashUnavailableException e) {
            view.showError(e.getMessage());
        }
    }

    /**
     * A path typed into the path bar (Ctrl+L); {@code ~} is the home folder, relative paths start at the
     * panel's folder. A file opens its folder with the file under the cursor.
     */
    public void goTo(Side side, String text) {
        if (text == null || text.isBlank()) return;
        // smb://nas/share, nfs://, davs:// or \\server\share: Connect to Server without the dialog.
        if (text.strip().matches("^[A-Za-z][A-Za-z0-9+.-]*://.*") || text.strip().startsWith("\\\\")) {
            try {
                connectAddress(NetworkAddress.parse(text), false);
            } catch (IllegalArgumentException e) {
                view.showError(e.getMessage());
            }
            return;
        }
        PanelState panel = panels.get(side);
        Path target = toPath(text, panel.dir);
        if (target == null) {
            view.showError("\"" + text + "\" is not a valid folder.");
            return;
        }
        if (!Files.isDirectory(target) && Files.exists(target) && target.getParent() != null) {
            load(side, target.getParent(), target.getFileName().toString());
        } else {
            load(side, target, null);
        }
    }

    /** Tab in the path bar. */
    public String completePath(Side side, String text) {
        Path base = panels.get(side).dir;
        return PathCompletion.complete(text, base != null ? base : home, home);
    }

    /** Copy Path in the context menu of the path bar. */
    public void copyPath(Path path) {
        view.copyToClipboard(path.toString());
        view.setStatus("Copied " + path + " to the clipboard.");
    }

    /** The other panel shows the same folder as the active one. */
    public void sameFolderInOtherPanel() {
        PanelState panel = panels.get(active);
        if (panel.dir != null) load(active.other(), panel.dir, null);
    }

    public void swapPanels() {
        Path left = panels.get(Side.LEFT).dir;
        Path right = panels.get(Side.RIGHT).dir;
        if (left == null || right == null) return;
        // Each panel takes its history along.
        PanelState l = panels.get(Side.LEFT);
        PanelState r = panels.get(Side.RIGHT);
        Deque<Path> back = l.back;
        Deque<Path> forward = l.forward;
        l.back = r.back;
        l.forward = r.forward;
        r.back = back;
        r.forward = forward;
        load(Side.LEFT, right, null, false);
        load(Side.RIGHT, left, null, false);
    }

    public void setShowHidden(boolean showHidden) {
        preferences = preferences.withShowHidden(showHidden);
        view.setShowHidden(showHidden);
        refresh();
    }

    /** View → Tree or Two Panels. */
    public void setViewMode(ViewMode mode) {
        if (mode == preferences.viewMode()) {
            view.setViewMode(mode);
            return;
        }
        preferences = preferences.withViewMode(mode);
        treeTarget = null;
        view.setViewMode(mode);
        if (mode == ViewMode.TREE && active != Side.LEFT) {
            // The tree continues with the folder that was in front.
            Path dir = panels.get(active).dir;
            panelActivated(Side.LEFT);
            if (dir != null) load(Side.LEFT, dir, null);
        }
        PanelState left = panels.get(Side.LEFT);
        if (left.dir != null) show(Side.LEFT, left.current == null ? null : left.current.name());
    }

    /** Open in Two Panels from a folder's context menu. */
    public void openInPanels(Path dir) {
        setViewMode(ViewMode.PANELS);
        panelActivated(Side.LEFT);
        load(Side.LEFT, dir, null);
    }

    public void setTwoPanels(boolean twoPanels) {
        preferences = preferences.withTwoPanels(twoPanels);
        view.setTwoPanels(twoPanels);
        if (!twoPanels && active != Side.LEFT) panelActivated(Side.LEFT);
    }

    // --8<-- [start:properties]
    /** Alt+Enter: the marked lines or the one under the cursor; the folder shown when nothing is chosen. */
    public void properties() {
        List<FileEntry> items = targets(active);
        PanelState panel = panels.get(active);
        if (items.isEmpty() && panel.dir != null) items = List.of(fileSystem.describe(panel.dir));
        showProperties(items);
    }

    /** Properties of a folder: the free space of a panel, or a folder in the tree. */
    public void propertiesOf(Path dir) {
        if (dir != null && dir.isAbsolute()) showProperties(List.of(fileSystem.describe(dir)));
    }

    private void showProperties(List<FileEntry> items) {
        if (items.isEmpty()) {
            view.setStatus("Nothing selected.");
            return;
        }
        if (view.showProperties(items)) {
            for (Side side : Side.values()) reload(side);
        }
    }
    // --8<-- [end:properties]

    public void copyPaths() {
        List<FileEntry> items = targets(active);
        if (items.isEmpty()) return;
        view.copyToClipboard(items.stream().map(e -> e.path().toString()).collect(Collectors.joining("\n")));
        view.setStatus("Copied " + Formats.count(items.size(), "path") + " to the clipboard.");
    }

    // ---- clipboard ------------------------------------------------------------------------------

    /** Ctrl+X: Paste moves the files. */
    public void cutFiles() {
        putOnClipboard(true);
    }

    /** Ctrl+C: Paste copies the files. */
    public void copyFiles() {
        putOnClipboard(false);
    }

    private void putOnClipboard(boolean cut) {
        List<FileEntry> items = targets(active);
        if (items.isEmpty()) {
            view.setStatus("Nothing selected.");
            return;
        }
        if (cut && refusePlaces(items)) return;
        view.putFilesOnClipboard(new ClipboardFiles(items.stream().map(FileEntry::path).toList(), cut));
        view.setStatus((cut ? "Cut " : "Copied ") + describe(items) + ". Paste with Ctrl+V.");
    }

    /** Ctrl+V: into the folder chosen in the tree, or the folder of the active panel. */
    public void paste() {
        Path dir = treeTarget != null ? treeTarget : panels.get(active).dir;
        if (dir != null) pasteInto(dir);
    }

    // --8<-- [start:paste]
    public void pasteInto(Path dir) {
        ClipboardFiles files = view.filesOnClipboard();
        if (files == null || files.paths().isEmpty()) {
            view.setStatus("There are no files on the clipboard.");
            return;
        }
        if (trash.isTrashFiles(dir)) {
            view.setStatus("Paste does not work in the trash; use Move to Trash.");
            return;
        }
        // Cut files are moved once; afterwards the clipboard no longer offers them.
        transferPaths(files.paths(), dir, files.cut(), () -> {
            if (files.cut()) edt.execute(() -> view.putFilesOnClipboard(new ClipboardFiles(List.of(), false)));
        });
    }
    // --8<-- [end:paste]

    // ---- drag and drop --------------------------------------------------------------------------

    // --8<-- [start:drop]
    /** Files dropped on a folder: moved or copied, or trashed when dropped on the trash. */
    public void drop(List<Path> sources, Path target, DropMode mode) {
        if (sources.isEmpty() || target == null || !target.isAbsolute() || describeDrop(sources, target, mode) == null) return;
        if (sources.stream().anyMatch(this::isPlace)) {
            view.setStatus(placeName(sources.stream().filter(this::isPlace).findFirst().orElseThrow())
                    + " cannot be moved, renamed or deleted.");
            return;
        }
        if (trash.isTrashFiles(target)) {
            trashPaths(sources);
            return;
        }
        transferPaths(sources, target, dropMoves(sources, target, mode), () -> {
        });
    }

    /**
     * What dropping would do, shown next to the mouse while dragging: {@code Move to "Projekte"}; null
     * where the files cannot go (into themselves, or back where they are).
     *
     * @param sources the dragged files; empty while another program does not tell them yet
     */
    public String describeDrop(List<Path> sources, Path target, DropMode mode) {
        if (target == null || !target.isAbsolute()) return null;
        for (Path source : sources) {
            if (target.startsWith(source) || isPlace(source)) return null;
        }
        if (trash.isTrashFiles(target)) {
            boolean fromTrash = sources.stream().anyMatch(p -> p.getParent() != null && trash.isTrashFiles(p.getParent()));
            return fromTrash ? null : "Move to Trash";
        }
        if (mode != DropMode.COPY && !sources.isEmpty() && sources.stream().allMatch(p -> target.equals(p.getParent()))) {
            return null;
        }
        boolean move = sources.isEmpty() ? mode == DropMode.MOVE : dropMoves(sources, target, mode);
        return (move ? "Move to \"" : "Copy to \"") + placeName(target) + "\"";
    }

    private boolean dropMoves(List<Path> sources, Path target, DropMode mode) {
        return mode == DropMode.MOVE || mode == DropMode.AUTO && fileSystem.sameFileSystem(sources.getFirst(), target);
    }
    // --8<-- [end:drop]

    // ---- folder tree ----------------------------------------------------------------------------

    /** A folder was chosen in the tree: the contents side shows it, and the commands work on it. */
    public void folderSelected(Path dir) {
        if (!dir.isAbsolute()) {
            networkSelected(dir);
            return;
        }
        Place drive = unmountedDrive(dir);
        if (drive != null) {
            mount(drive, true);
            return;
        }
        treeTarget = dir;
        if (active != Side.LEFT) {
            active = Side.LEFT;
            view.setActive(Side.LEFT);
        }
        PanelState panel = panels.get(Side.LEFT);
        if (!dir.equals(panel.dir)) load(Side.LEFT, dir, null);
    }

    /** The tree got the keyboard focus. */
    public void treeFocused(Path dir) {
        // A drive that is not mounted yet has no folder for the commands to work on.
        if (dir != null) treeTarget = dir.isAbsolute() && unmountedDrive(dir) == null ? dir : null;
    }

    /** A folder of the tree is opened for the first time, or read again: its sub-folders. */
    public void expandFolder(Path dir) {
        if (!dir.isAbsolute()) {
            expandNetwork(dir);
            return;
        }
        Place drive = unmountedDrive(dir);
        if (drive != null) {
            view.showFolders(dir, List.of());
            mount(drive, false);
            return;
        }
        boolean showHidden = preferences.showHidden();
        async(() -> fileSystem.folders(dir, showHidden), folders -> view.showFolders(dir, folders),
                error -> view.showFolders(dir, List.of()));
    }

    // --8<-- [start:refresh-places]
    /**
     * Home, trash, file system and the drives; called again every few seconds while the tree shows. A
     * USB stick plugged in while Files is open is mounted at once; one that was there before Files started,
     * or that the user unmounted, waits until it is chosen.
     */
    public void refreshPlaces() {
        AtomicReference<List<NetworkMount>> mounts = new AtomicReference<>(List.of());
        async(() -> {
            mounts.set(network.mounts());
            return allPlaces();
        }, found -> {
            Set<String> devices = new HashSet<>();
            for (Place place : found) if (place.drive() != null) devices.add(place.drive().device());
            unmountedByUser.retainAll(devices);
            if (knownDevices != null) {
                for (Place place : found) {
                    if (place.needsMount() && !knownDevices.contains(place.drive().device())
                            && !unmountedByUser.contains(place.drive().device())) {
                        mount(place, false);
                    }
                }
            }
            knownDevices = devices;
            leaveVanishedDrives(found);
            if (!found.equals(places)) {
                places = found;
                showPlaces(found);
            }
            showNetwork(mounts.get(), false);
            updatePlacesBar();
            discover(false);
        }, error -> LOG.debug("Cannot read the places: {}", error));
    }

    /**
     * A drive that was mounted is gone (pulled out, or its connection dropped): panels that showed it go to
     * the home folder, instead of showing a folder that cannot be read any more.
     */
    private void leaveVanishedDrives(List<Place> found) {
        Set<Path> stillMounted = new HashSet<>();
        for (Place place : found) {
            if (place.drive() != null && place.drive().mounted()) stillMounted.add(place.drive().mountPoint());
        }
        for (Place old : places) {
            Drive drive = old.drive();
            if (drive == null || !drive.mounted() || stillMounted.contains(drive.mountPoint())
                    || changingDrives.contains(drive.device())) continue;
            boolean shown = false;
            for (Side side : Side.values()) {
                PanelState panel = panels.get(side);
                if (panel.dir != null && panel.dir.startsWith(drive.mountPoint())) {
                    load(side, home, null);
                    shown = true;
                }
            }
            if (treeTarget != null && treeTarget.startsWith(drive.mountPoint())) treeTarget = null;
            if (shown) view.setStatus(drive.name() + " was disconnected.");
        }
    }

    private void showPlaces(List<Place> found) {
        view.setPlaces(found);
        updatePlacesBar();
    }

    // --8<-- [start:places-bar]
    /**
     * The places bar of the two-panel view: Home, File System, Trash and the drives as in the tree, then the
     * network drives that are connected or saved, and Connect to Server.
     */
    List<Place> placesBar() {
        List<Place> bar = new ArrayList<>();
        for (Place place : places) if (place.kind() != Place.Kind.NETWORK) bar.add(place);
        Set<Path> seen = new HashSet<>();
        for (Place top : networkTree.top()) {
            if (top.kind() == Place.Kind.SERVER) {
                // A server the user keeps (logged in to, or added with Connect to Server) gets a button of its own,
                // which lists its shares; the shares that are connected or kept follow it.
                if (isSaved(top)) bar.add(top);
                for (Place share : sharesOf(top)) addShare(bar, seen, share);
            } else {
                addShare(bar, seen, top);
            }
        }
        bar.add(new Place("Connect…", Place.CONNECT_PATH, Place.Kind.CONNECT));
        return bar;
    }

    /** A network drive is in the places bar while it is connected or kept. */
    private void addShare(List<Place> bar, Set<Path> seen, Place place) {
        if (place.kind() != Place.Kind.SHARE || !seen.add(place.path())) return;
        boolean saved = place.address() != null && networkData.find(place.address().shareAddress()) != null;
        if (!place.isVirtual() || saved) bar.add(place);
    }

    /** The shares of a server, as far as they were read; empty before. */
    List<Place> sharesOf(Place server) {
        return networkTree.children().getOrDefault(server.path(), List.of());
    }

    /** Read Shares Again in the menu of a server in the places bar; the menu opens again with them. */
    public void readShares(Place server) {
        listShares(server, null, () -> view.showPlaceMenu(server));
    }

    /** Whether the shares of this server were read since Files started. */
    boolean sharesRead(Place server) {
        return server.address() != null && shareLists.containsKey(server.address().server().key());
    }
    // --8<-- [end:places-bar]

    private void updatePlacesBar() {
        List<Place> bar = placesBar();
        if (bar.equals(lastPlacesBar)) return;
        lastPlacesBar = bar;
        view.setPlacesBar(bar);
    }

    /** A place of the places bar: shown in the active panel, after mounting or connecting it. */
    public void placeChosen(Place place) {
        treeTarget = null;
        if (place.needsMount()) {
            mount(place, true);
        } else if (place.kind() == Place.Kind.CONNECT) {
            connectToServer(null);
        } else if (place.kind() == Place.Kind.SERVER) {
            // The button shows the shares in its menu; they are read first if Files has not seen them yet.
            if (sharesRead(place)) view.showPlaceMenu(place);
            else listShares(place, null, () -> view.showPlaceMenu(place));
        } else if (place.needsConnect()) {
            connect(place, true);
        } else if (!place.isVirtual()) {
            if (place.kind() == Place.Kind.TRASH) {
                goTrash();
            } else {
                load(active, place.path(), null);
            }
        }
    }

    /** Home, trash, file system, the drives and Network. */
    private List<Place> allPlaces() {
        List<Place> all = new ArrayList<>(DriveService.withDrives(fileSystem.places(home, trash.homeTrashFiles()), drives.drives()));
        all.add(NetworkPlaces.network());
        return all;
    }
    // --8<-- [end:refresh-places]

    // ---- drives ---------------------------------------------------------------------------------

    private record Mounted(Path mountPoint, List<Place> places) {
    }

    // --8<-- [start:mount]
    /**
     * Mounts a drive; {@code open} shows it on the contents side afterwards. A drive that was pulled out
     * and plugged in again is looked up anew first, as it may have another device name now. If its file
     * system needs a check (it lost its connection while mounted), Files offers to repair it and mounts it
     * afterwards.
     */
    public void mount(Place place, boolean open) {
        Drive drive = place.drive();
        if (drive == null || !changingDrives.add(drive.device())) return;
        unmountedByUser.remove(drive.device());
        view.setStatus("Mounting " + drive.name() + " …");
        asyncTry(() -> {
            Drive current = drives.current(drive);
            if (current == null) throw new FileOperationException(drive.name() + " is no longer connected.");
            Path mountPoint = drives.mount(current);
            return new Mounted(mountPoint, allPlaces());
        }, mounted -> mounted(drive, mounted, open), error -> {
            changingDrives.remove(drive.device());
            if (error instanceof NeedsRepairException repair) offerRepair(repair, open);
            else mountFailed(error.getMessage());
        });
    }

    private void mounted(Drive drive, Mounted mounted, boolean open) {
        changingDrives.remove(drive.device());
        places = mounted.places();
        showPlaces(places);
        view.setStatus(drive.name() + " is ready.");
        if (open) {
            if (active != Side.LEFT && treeView()) panelActivated(Side.LEFT);
            treeTarget = null;
            load(treeView() ? Side.LEFT : active, mounted.mountPoint(), null);
        }
    }

    private void mountFailed(String message) {
        view.setStatus(" ");
        view.showError(message);
        refreshPlaces();
    }

    // --8<-- [start:repair]
    /** The file system needs a check: asks once, repairs it and mounts the drive again. */
    private void offerRepair(NeedsRepairException problem, boolean open) {
        Drive drive = problem.drive();
        if (!view.confirm("Repair " + drive.name(), drive.name() + " was not removed safely (or lost its connection)"
                + " and must be checked before it can be used.\n\nCheck and repair it now, then open it?"
                + "\nThis can take a few minutes on a large disk.")) {
            view.setStatus(drive.name() + " was not mounted.");
            return;
        }
        if (!changingDrives.add(drive.device())) return;
        view.setStatus("Checking and repairing " + drive.name() + " …");
        asyncTry(() -> {
            drives.repair(drive);
            return new Mounted(drives.mount(drive), allPlaces());
        }, mounted -> {
            view.setStatus(drive.name() + " was repaired.");
            mounted(drive, mounted, open);
        }, error -> {
            changingDrives.remove(drive.device());
            mountFailed(error.getMessage());
        });
    }
    // --8<-- [end:repair]
    // --8<-- [end:mount]

    /** Unmount: the drive stays plugged in, but can be pulled out. */
    public void unmount(Place place) {
        changeDrive(place, false);
    }

    /** Eject: unmounts everything on the drive and switches it off or opens the tray. */
    public void eject(Place place) {
        changeDrive(place, true);
    }

    /** Format… is offered for sticks, cards and disks (not discs) while the disk tool is installed. */
    public boolean canFormat(Place place) {
        return place != null && place.drive() != null && !place.drive().optical() && opener.canFormat();
    }

    /** Format…: the disk tool opens with its format dialog for the whole drive, and asks before it erases. */
    public void format(Place place) {
        if (!canFormat(place)) return;
        try {
            opener.format(place.drive().disk());
        } catch (RuntimeException e) {
            view.showError(e.getMessage());
        }
    }

    // --8<-- [start:eject]
    private void changeDrive(Place place, boolean eject) {
        Drive drive = place.drive();
        if (drive == null || !changingDrives.add(drive.device())) return;
        if (busy && !view.confirm(eject ? "Eject" : "Unmount",
                "A file operation is still running. " + (eject ? "Eject" : "Unmount") + " " + drive.name() + " anyway?")) {
            changingDrives.remove(drive.device());
            return;
        }
        // Panels that show something on the drive go home first.
        if (drive.mounted()) {
            for (Side side : Side.values()) {
                PanelState panel = panels.get(side);
                if (panel.dir != null && panel.dir.startsWith(drive.mountPoint())) load(side, home, null);
            }
            if (treeTarget != null && treeTarget.startsWith(drive.mountPoint())) treeTarget = null;
        }
        unmountedByUser.add(drive.device());
        view.setStatus((eject ? "Ejecting " : "Unmounting ") + drive.name() + " …");
        async(() -> {
            if (eject) drives.eject(drive);
            else drives.unmount(drive);
            return allPlaces();
        }, found -> {
            changingDrives.remove(drive.device());
            places = found;
            showPlaces(found);
            view.setStatus(drive.name() + (drive.optical() && eject ? " is ejected." : " can be removed now."));
        }, error -> {
            changingDrives.remove(drive.device());
            unmountedByUser.remove(drive.device());
            view.showError(error);
        });
    }
    // --8<-- [end:eject]

    // ---- network --------------------------------------------------------------------------------

    /** How often Files asks gvfs again which servers announce themselves. */
    private static final long DISCOVERY_INTERVAL_NANOS = 30_000_000_000L;

    // --8<-- [start:show-network]
    /** Puts the servers, shares and connected folders into the tree, when something changed (or always). */
    private void showNetwork(List<NetworkMount> mounts, boolean always) {
        NetworkPlaces.Tree tree = NetworkPlaces.build(discovered, networkData.locations(), mounts, shareLists);
        if (!always && tree.equals(networkTree)) return;
        networkTree = tree;
        view.showPlaces(Place.NETWORK_PATH, tree.top(), true);
        for (Place server : tree.top()) {
            if (server.kind() != Place.Kind.SERVER) continue;
            view.showPlaces(server.path(), tree.children().getOrDefault(server.path(), List.of()),
                    shareLists.containsKey(server.address().server().key()));
        }
        view.setFolderNames(tree.folderNames());
        updatePlacesBar();
    }
    // --8<-- [end:show-network]

    /** Asks gvfs for the servers in the network, at most every 30 seconds unless {@code now}. */
    private void discover(boolean now) {
        long time = System.nanoTime();
        if (discovering || !now && lastDiscovery != Long.MIN_VALUE && time - lastDiscovery < DISCOVERY_INTERVAL_NANOS) return;
        discovering = true;
        async(network::discover, found -> {
            discovering = false;
            lastDiscovery = System.nanoTime();
            discovered = found;
            showNetwork(networkTree.mounts(), false);
        }, error -> discovering = false);
    }

    /** Reads what is connected again and shows it. */
    private void refreshNetwork() {
        async(network::mounts, mounts -> showNetwork(mounts, false), error -> LOG.debug("Cannot read the mounts: {}", error));
    }

    /** A network entry without a folder was chosen in the tree. */
    private void networkSelected(Path dir) {
        treeTarget = null;
        Place place = dir.equals(Place.NETWORK_PATH) ? NetworkPlaces.network() : networkTree.find(dir);
        if (place == null) return;
        switch (place.kind()) {
            case CONNECT -> connectToServer(null);
            case SHARE -> connect(place, true);
            case SERVER -> view.setStatus("The shares of " + place.name() + ". Choose one to connect it.");
            default -> view.setStatus(discovered.isEmpty() && networkTree.top().size() <= 1
                    ? "No servers found yet. Connect to Server (Ctrl+K) adds one by its name or address."
                    : "Servers in this network. Connect to Server (Ctrl+K) adds one that is not found.");
        }
    }

    /** A network entry is opened in the tree: the servers, or the shares of a server, or a share connects. */
    private void expandNetwork(Path dir) {
        if (dir.equals(Place.NETWORK_PATH)) {
            view.showPlaces(dir, networkTree.top(), true);
            discover(true);
            return;
        }
        Place place = networkTree.find(dir);
        if (place != null && place.kind() == Place.Kind.SERVER) {
            listShares(place, null);
        } else if (place != null && place.needsConnect()) {
            view.showFolders(dir, List.of());
            connect(place, false);
        } else {
            view.showFolders(dir, List.of());
        }
    }

    // --8<-- [start:list-shares]
    /**
     * Reads the shares of a server: as the user it was logged in to before, otherwise as a guest; if the server
     * shows them to registered users only, the log-in dialog asks.
     *
     * @param login null for the saved login or guest
     */
    private void listShares(Place server, LoginChoice login) {
        listShares(server, login, null);
    }

    /** @param then runs on the EDT once the shares were read, or null */
    private void listShares(Place server, LoginChoice login, Runnable then) {
        NetworkAddress address = server.address();
        String key = address.server().key();
        if (!connecting.add(key)) return;
        NetworkRepository.Data data = networkData;
        view.setStatus("Reading the shares of " + server.name() + " …");
        asyncTry(() -> {
            Credentials credentials = login != null ? login.credentials() : savedCredentials(data, address.server());
            return network.shares(address, credentials);
        }, shares -> {
            connecting.remove(key);
            shareLists.put(key, shares);
            if (login != null) rememberLogin(address.server(), login, false);
            showNetwork(networkTree.mounts(), true);
            view.setStatus(shares.isEmpty() ? server.name() + " shows no shares." : Formats.count(shares.size(), "share")
                    + " on " + server.name() + ".");
            if (then != null) then.run();
        }, error -> {
            connecting.remove(key);
            if (error instanceof NetworkLoginException login1) {
                LoginChoice choice = askLogin(address.server(), server.name(), login1, null);
                if (choice != null) {
                    listShares(server, choice, then);
                    return;
                }
            } else {
                view.showError(error.getMessage());
            }
            view.showPlaces(server.path(), networkTree.children().getOrDefault(server.path(), List.of()), false);
            view.setStatus("The shares of " + server.name() + " were not read.");
        });
    }
    // --8<-- [end:list-shares]

    /** Connects a share; {@code open} shows it on the contents side afterwards. */
    public void connect(Place share, boolean open) {
        if (share.address() == null) return;
        if (!share.isVirtual()) {
            if (open) openNetworkFolder(share.path());
            return;
        }
        connect(share.address(), share.name(), open, null);
    }

    /** Log In As: connects a share with a user name and password asked for first. */
    public void logInAs(Place share) {
        if (share.address() == null) return;
        if (share.kind() == Place.Kind.SERVER) {
            LoginChoice choice = askLogin(share.address().server(), share.name(), null, null);
            if (choice != null) listShares(share, choice);
            return;
        }
        LoginChoice choice = askLogin(share.address(), share.name(), null, autoConnectOf(share.address()));
        if (choice != null) connect(share.address(), share.name(), true, choice);
    }

    // --8<-- [start:connect]
    /**
     * Connects with the given login, or the saved one (password from the keyring), or as a guest. When the server
     * wants a password, the log-in dialog asks and the connection is tried again.
     */
    private void connect(NetworkAddress address, String name, boolean open, LoginChoice login) {
        String key = address.shareAddress().key();
        if (!connecting.add(key)) return;
        NetworkRepository.Data data = networkData;
        view.setStatus("Connecting to " + name + " …");
        asyncTry(() -> {
            Credentials credentials = login != null ? login.credentials() : savedCredentials(data, address);
            return network.connect(address, credentials);
        }, folder -> {
            connecting.remove(key);
            if (login != null) rememberLogin(address.shareAddress(), login, true);
            view.setStatus(name + " is connected.");
            async(network::mounts, mounts -> {
                showNetwork(mounts, false);
                if (open) openNetworkFolder(folder);
            }, error -> {
                if (open) openNetworkFolder(folder);
            });
        }, error -> {
            connecting.remove(key);
            if (error instanceof NetworkLoginException needed) {
                LoginChoice choice = askLogin(address, name, needed, autoConnectOf(address));
                if (choice != null) connect(address, name, open, choice);
                else view.setStatus(name + " is not connected.");
            } else {
                view.showError(error.getMessage());
            }
        });
    }
    // --8<-- [end:connect]

    private void openNetworkFolder(Path folder) {
        if (active != Side.LEFT && treeView()) panelActivated(Side.LEFT);
        treeTarget = null;
        load(treeView() ? Side.LEFT : active, folder, null);
    }

    /**
     * The saved login of a share (or of its server), with the password from the keyring; guest if it was saved
     * as guest; null (try as guest) if nothing is saved. Runs in the background: the keyring is a program.
     *
     * @throws NetworkLoginException if a user is saved but no password
     */
    private Credentials savedCredentials(NetworkRepository.Data data, NetworkAddress address) {
        SavedLocation saved = data.find(address.shareAddress());
        if (saved == null && address.isSmb()) saved = data.find(address.server());
        NetworkAddress login = saved != null ? saved.address() : address;
        if (saved != null && saved.guest()) return Credentials.GUEST;
        if (login.user().isEmpty()) return null;
        String password = password(login);
        if (password == null) {
            throw new NetworkLoginException("Enter the password for " + login.user() + " on " + address.serverName() + ".", false);
        }
        return Credentials.of(login.user(), login.domain(), password);
    }

    private String password(NetworkAddress login) {
        String key = login.uri();
        String session;
        synchronized (sessionPasswords) {
            session = sessionPasswords.get(key);
        }
        return session != null ? session : passwords.lookup(key).orElse(null);
    }

    private Boolean autoConnectOf(NetworkAddress address) {
        SavedLocation saved = networkData.find(address.shareAddress());
        return saved != null && saved.autoConnect();
    }

    /** The log-in dialog for a server or share; null if cancelled. */
    private LoginChoice askLogin(NetworkAddress address, String name, NetworkLoginException reason, Boolean autoConnect) {
        SavedLocation saved = networkData.find(address.shareAddress());
        if (saved == null && address.isSmb()) saved = networkData.find(address.server());
        NetworkAddress known = saved != null && !saved.address().user().isEmpty() ? saved.address() : address;
        String user = !known.user().isEmpty() ? known.user() : System.getProperty("user.name", "");
        String message = reason == null ? "Log in to " + (address.isSmb() && !address.share().isEmpty()
                ? "the share " + address.share() + " on " + address.serverName() : name) + "."
                : reason.rejected() ? reason.getMessage() + " Please try again." : reason.getMessage();
        return view.askLogin(new LoginRequest("Log In to " + address.serverName(), message, user, known.domain(),
                address.isSmb(), false, true, autoConnect, passwords.isPersistent()));
    }

    // --8<-- [start:remember]
    /**
     * After a successful log-in: user, workgroup and guest go to network.conf, the password to the keyring
     * (or into memory, without "Remember"); "Connect again at login" updates the autostart entry.
     */
    private void rememberLogin(NetworkAddress address, LoginChoice login, boolean share) {
        Credentials credentials = login.credentials();
        NetworkAddress withLogin = NetworkService.login(address, credentials);
        SavedLocation old = networkData.find(address);
        SavedLocation saved = new SavedLocation(old != null ? old.name() : "", withLogin, credentials.guest(),
                old == null || old.keep(), share && login.autoConnect());
        networkData = networkData.with(saved);
        NetworkRepository.Data data = networkData;
        String key = withLogin.uri();
        if (!credentials.guest()) {
            synchronized (sessionPasswords) {
                sessionPasswords.put(key, credentials.password());
            }
        }
        executor.execute(() -> {
            try {
                networkRepository.save(data);
                autostart.update(data.anyAutoConnect());
                if (!credentials.guest() && login.remember()) {
                    passwords.store(key, "File Manager: " + withLogin.user() + " on " + withLogin.serverName()
                            + (withLogin.share().isEmpty() ? "" : "/" + withLogin.share()), credentials.password());
                }
            } catch (RuntimeException e) {
                LOG.warn("Cannot save the login for {}", address, e);
            }
        });
    }
    // --8<-- [end:remember]

    /** Disconnect: panels that show something on the share go home first. */
    public void disconnect(Place share) {
        NetworkMount mount = networkTree.mountOf(share.path());
        if (mount == null) return;
        if (busy && !view.confirm("Disconnect", "A file operation is still running. Disconnect " + share.name() + " anyway?")) return;
        for (Side side : Side.values()) {
            PanelState panel = panels.get(side);
            if (panel.dir != null && panel.dir.startsWith(mount.root())) load(side, home, null);
        }
        if (treeTarget != null && treeTarget.startsWith(mount.root())) treeTarget = null;
        view.setStatus("Disconnecting " + share.name() + " …");
        async(() -> {
            network.disconnect(mount);
            return network.mounts();
        }, mounts -> {
            showNetwork(mounts, false);
            view.setStatus(share.name() + " is disconnected.");
        }, view::showError);
    }

    /** Forget Password: out of the keyring and memory; the next connection asks again. */
    public void forgetPassword(Place place) {
        SavedLocation saved = place.address() == null ? null : networkData.find(place.address().shareAddress());
        NetworkAddress login = saved != null ? saved.address() : place.address();
        if (login == null || login.user().isEmpty()) {
            view.setStatus("No password is stored for " + place.name() + ".");
            return;
        }
        String key = login.uri();
        synchronized (sessionPasswords) {
            sessionPasswords.remove(key);
        }
        async(() -> {
            passwords.delete(key);
            return null;
        }, ignored -> view.setStatus("The password for " + place.name() + " is forgotten."), view::showError);
    }

    /** Whether Files keeps a login or an entry for this server or share. */
    public boolean isSaved(Place place) {
        return place.address() != null && networkData.find(place.kind() == Place.Kind.SERVER
                ? place.address().server() : place.address().shareAddress()) != null;
    }

    /** Remove from Network: the entry, its login and its password; a server takes its shares along. */
    public void removeFromNetwork(Place place) {
        if (place.address() == null || !view.confirm("Remove from Network", "Remove " + place.name()
                + " from Network?\nIts saved user name and password are removed, too. It stays in the list while it is found in the network.")) {
            return;
        }
        NetworkAddress address = place.kind() == Place.Kind.SERVER ? place.address().server() : place.address().shareAddress();
        List<NetworkAddress> removed = new ArrayList<>();
        NetworkRepository.Data data = networkData;
        for (SavedLocation location : data.locations()) {
            boolean same = location.address().key().equals(address.key());
            boolean onServer = place.kind() == Place.Kind.SERVER && location.address().server().key().equals(address.key());
            if (same || onServer) {
                removed.add(location.address());
                data = data.without(location.address());
            }
        }
        networkData = data;
        NetworkRepository.Data saved = data;
        for (NetworkAddress login : removed) {
            synchronized (sessionPasswords) {
                sessionPasswords.remove(login.uri());
            }
        }
        if (place.kind() == Place.Kind.SERVER) shareLists.remove(address.key());
        showNetwork(networkTree.mounts(), false);
        async(() -> {
            networkRepository.save(saved);
            autostart.update(saved.anyAutoConnect());
            for (NetworkAddress login : removed) if (!login.user().isEmpty()) passwords.delete(login.uri());
            return null;
        }, ignored -> view.setStatus(place.name() + " is removed from Network."), view::showError);
    }

    /** Copy Network Address: {@code smb://mycloudex2ultra/Public/Photos} for a folder on a share, or the entry's own. */
    public void copyNetworkAddress(Path dir, Place place) {
        String text = null;
        if (place != null && place.address() != null && place.isVirtual()) {
            text = place.address().plainUri();
        } else if (dir != null && dir.isAbsolute()) {
            NetworkMount mount = networkTree.mountOf(dir);
            NetworkAddress address = mount == null ? null : mount.addressOf(dir);
            if (address != null) text = address.plainUri();
        }
        if (text == null) {
            view.setStatus("This folder is not on a network share.");
            return;
        }
        view.copyToClipboard(text);
        view.setStatus("Copied " + text + " to the clipboard.");
    }

    /** Whether the folder lies on a connected network share. */
    public boolean isOnNetwork(Path dir) {
        return dir != null && dir.isAbsolute() && networkTree.mountOf(dir) != null;
    }

    /** The connected share whose folder is {@code dir}, or null. */
    public Place networkShare(Path dir) {
        Place place = dir == null ? null : networkTree.find(dir);
        return place != null && place.kind() == Place.Kind.SHARE ? place : null;
    }

    // --8<-- [start:connect-to-server]
    /** File → Connect to Server (Ctrl+K). */
    public void connectToServer() {
        connectToServer(null);
    }

    private void connectToServer(NetworkAddress initial) {
        ConnectChoice choice = view.askConnect(networkData.recent(), initial);
        if (choice != null) connectAddress(choice.address(), choice.keep());
    }

    /**
     * Connects an address from Connect to Server or the path bar. A server alone (smb://nas) shows its shares in the
     * tree; a share or folder connects and opens.
     */
    void connectAddress(NetworkAddress address, boolean keep) {
        NetworkRepository.Data data = networkData.withRecent(address);
        if (keep && data.find(address.isSmb() && address.share().isEmpty() ? address.server() : address.shareAddress()) == null) {
            NetworkAddress entry = address.isSmb() ? (address.share().isEmpty() ? address.server() : address.shareAddress()) : address;
            data = data.with(new SavedLocation("", entry, false, true, false));
        }
        networkData = data;
        NetworkRepository.Data toSave = data;
        executor.execute(() -> {
            try {
                networkRepository.save(toSave);
            } catch (RuntimeException e) {
                LOG.warn("Cannot save the network servers", e);
            }
        });
        if (address.isSmb() && address.share().isEmpty()) {
            Place server = new Place(address.serverName(), Place.networkPath(address.server()), Place.Kind.SERVER, null, address.server());
            showNetwork(networkTree.mounts(), false);
            listShares(server, null);
            return;
        }
        // The folder below the share opens once the share is connected.
        String name = address.isSmb() ? address.share() + " on " + address.serverName() : address.serverName();
        NetworkMount mounted = networkTree.mounts().stream().filter(m -> m.folderOf(address) != null).findFirst().orElse(null);
        if (mounted != null) {
            openNetworkFolder(mounted.folderOf(address));
            return;
        }
        connect(address, name, true, null);
    }
    // --8<-- [end:connect-to-server]

    /** The drive place that stands for {@code dir} while it waits to be mounted, or null. */
    private Place unmountedDrive(Path dir) {
        return places.stream().filter(p -> p.needsMount() && p.path().equals(dir)).findFirst().orElse(null);
    }

    /** The folder of the active panel, for the window title. */
    public Path activeDir() {
        return panels.get(active).dir;
    }

    public Side activeSide() {
        return active;
    }

    // ---- helpers --------------------------------------------------------------------------------

    /** Typed path: {@code ~} expands to the home folder, relative paths start at {@code base}. */
    Path toPath(String text, Path base) {
        String value = text.strip();
        if (value.isEmpty()) return null;
        try {
            Path path;
            if (value.equals("~")) path = home;
            else if (value.startsWith("~/")) path = home.resolve(value.substring(2));
            else path = Path.of(value);
            if (!path.isAbsolute()) path = (base != null ? base : home).resolve(path);
            return path.normalize();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    /** Like {@link #async}, with the failure itself, so a login can be told from other errors. */
    private <T> void asyncTry(Supplier<T> task, Consumer<T> onSuccess, Consumer<FileOperationException> onError) {
        executor.execute(() -> {
            try {
                T result = task.get();
                edt.execute(() -> onSuccess.accept(result));
            } catch (FileOperationException e) {
                edt.execute(() -> onError.accept(e));
            } catch (RuntimeException e) {
                LOG.error("Unexpected failure", e);
                edt.execute(() -> onError.accept(new FileOperationException("Unexpected error: " + e, e)));
            }
        });
    }

    private <T> void async(Supplier<T> task, Consumer<T> onSuccess, Consumer<String> onError) {
        executor.execute(() -> {
            try {
                T result = task.get();
                edt.execute(() -> onSuccess.accept(result));
            } catch (FileOperationException e) {
                edt.execute(() -> onError.accept(e.getMessage()));
            } catch (RuntimeException e) {
                LOG.error("Unexpected failure", e);
                edt.execute(() -> onError.accept("Unexpected error: " + e));
            }
        });
    }
}
