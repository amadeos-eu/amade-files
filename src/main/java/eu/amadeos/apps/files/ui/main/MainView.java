package eu.amadeos.apps.files.ui.main;

import eu.amadeos.apps.files.domain.ClipboardFiles;
import eu.amadeos.apps.files.domain.FileEntry;
import eu.amadeos.apps.files.domain.NetworkAddress;
import eu.amadeos.apps.files.domain.Place;
import eu.amadeos.apps.files.domain.Side;
import eu.amadeos.apps.files.domain.SortOrder;
import eu.amadeos.apps.files.domain.ViewMode;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * What the presenter needs from the main window. All methods run on the EDT.
 */
public interface MainView {
    /**
     * @param entries   sorted, the parent entry first
     * @param focusName the entry to put the cursor on, null for the first line
     */
    void showDirectory(Side side, Path dir, List<FileEntry> entries, SortOrder sort, String focusName);

    void setPanelStatus(Side side, String text);

    /** Which of Back, Forward and Up the panel can do now. */
    void setNavigation(Side side, boolean back, boolean forward, boolean up);

    /** The panel shows a trash: origin and deletion date instead of modification date and permissions. */
    void setTrashView(Side side, boolean trash);

    void setActive(Side side);

    void setTwoPanels(boolean twoPanels);

    /** Folder tree or two panels; the tree view shows the left panel next to the tree. */
    void setViewMode(ViewMode mode);

    /** The places bar above each panel in the two-panel view: home, drives, network drives. */
    void setPlacesBar(List<Place> places);

    /** Opens the menu of a place below its button in the places bar of the active panel (a server: its shares). */
    void showPlaceMenu(Place place);

    /** The top level of the folder tree. */
    void setPlaces(List<Place> places);

    /** The sub-folders of a folder in the tree, after it was asked for with {@code MainPresenter.expandFolder}. */
    void showFolders(Path dir, List<Path> folders);

    /**
     * The servers below Network, or the shares below a server, in the tree; {@code complete} is false while the
     * shares of a server were not read yet.
     */
    void showPlaces(Path parent, List<Place> places, boolean complete);

    /** Names for the folders of connected network shares, for the path bars and the title. */
    void setFolderNames(Map<Path, String> names);

    /** Asks for user, workgroup and password, or guest; null if cancelled. */
    LoginChoice askLogin(LoginRequest request);

    /** Connect to Server; null if cancelled. */
    ConnectChoice askConnect(List<NetworkAddress> recent, NetworkAddress initial);

    /** Reads the folders of the tree again that were read before. */
    void refreshFolders();

    void setShowHidden(boolean showHidden);

    void setStatus(String text);

    void showError(String message);

    boolean confirm(String title, String message);

    /** A line of text; null if cancelled. */
    String askText(String title, String message, String initial);

    ConflictChoice askConflict(FileEntry source, FileEntry target);

    /** Name and format of a new archive; null if cancelled. */
    ArchiveChoice askArchive(String message, String initialName);

    /** Shows a progress dialog; {@code cancel} runs when the user presses Cancel. */
    ProgressView showProgress(String title, Runnable cancel);

    /**
     * Properties of the entries (one, or several with their total); waits until the dialog is closed.
     *
     * @return whether the permissions were changed
     */
    boolean showProperties(List<FileEntry> entries);

    void copyToClipboard(String text);

    /** Files for Paste here and in other file managers; an empty list clears them. */
    void putFilesOnClipboard(ClipboardFiles files);

    /** The files on the clipboard, null if there are none. */
    ClipboardFiles filesOnClipboard();

    void dispose();
}
