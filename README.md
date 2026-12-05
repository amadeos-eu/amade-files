# amade-files

**amade-files** is the File Manager of the [amadeOS](https://github.com/amadeos-eu/amadeos) desktop, in
Java Swing with the look of the CDE desktop. It has two views: a **folder tree** next to the contents
of the chosen folder, worked with the mouse (context menus, drag and drop), and **two panels** side by
side with the function-key bar and the keyboard of the orthodox file managers (Midnight Commander,
Total Commander, gnome-commander).

![The tree view](docs/screenshots/amade-files.png)

![License](https://img.shields.io/badge/license-EUPL--1.2-blue)
![Java](https://img.shields.io/badge/Java-25-orange)
![Debian](https://img.shields.io/badge/Debian-package-red)

> Status: early development. Browsing in both views, copy, move, rename, new folder, cut and
> paste, drag and drop, trash (with restore and empty) and permanent delete work; see *Roadmap*.

---

## Window layout

*View → Tree* (Ctrl+1) and *View → Two Panels* (Ctrl+2) switch between the views; the choice is kept.
The tree view is the default.

### Tree view

```
┌ File Manager - /home/ralf/Dokumente ──────────────────────────────────┐
│ File  Edit  View  Go                                             Help │
├───────────────────────────────────────────────────────────────────────┤
│ [/] [home] [ralf] [Dokumente]                                         │  ← path bar
├──────────────────┬────────────────────────────────────────────────────┤
│ ▾ Home (ralf)    │ Name ▲            Size    Modified      Permissions│
│   ▸ Bilder       │ Briefe            <DIR>   20.10. 09:12  rwxr-xr-x  │
│   ▾ Dokumente    │ Projekte          <DIR>   22.10. 17:40  rwxr-xr-x  │
│     ▸ Briefe     │ brief.odt         24 KB   12.10. 16:02  rw-r--r--  │
│     ▸ Projekte   │ notizen.txt       3 KB    23.10. 12:30  rw-r--r--  │
│   Trash          │                                                    │
│ ▸ File System    │                                                    │
│ ▸ USB-STICK      │                                                    │
│ ▾ Network        │                                                    │
│   ▸ MyCloudEX2Ultra                                                   │
│   Connect to Server…                                                  │
├──────────────────┴─────────────────┬──────────────────────────────────┤
│ 2 of 11 selected, 27 KB · 18 GB free │ Copied 2 items. Paste with Ctrl+V. │
└───────────────────────────────────────────────────────────────────────┘
```

- **Folder tree** with Home, the Trash, the File System, every mounted medium below `/media`,
  `/run/media` and `/mnt`, and every USB stick, memory card, external disk and disc that is plugged in
  (they appear and disappear within a few seconds; see *USB sticks and other drives*), and **Network**
  with the servers and shares of the network (see *Network drives*). Folders are read
  when they are opened for the first time, so a slow network share never blocks the window. The
  tree follows the folder shown on the right.
- **Contents** of the chosen folder, without a `..` line. Selection works as in other graphical file
  managers: a click selects one line, Ctrl+click adds or removes, Shift+click selects a range. The
  keys of the two-panel view (Insert, F2 to F8, …) work here too.
- **Context menus** (right mouse button) on files, on the free space and on folders in the tree:
  Open, Open in Two Panels, View, Edit, Extract Here, Extract To…, Cut, Copy, Paste, Rename, Compress…,
  Move to Trash, Delete Permanently, New Folder, Copy Path, Properties…; in the trash Restore and Empty Trash; on
  drives Mount, Unmount and Safely Remove (Eject for discs). While the tree has the keyboard focus,
  F2, Delete, Ctrl+X/C/V and the menus work on the folder chosen in it. Home, Trash, File System and
  media cannot be moved, renamed or deleted.
- **Drag and drop** onto a folder in the tree or in the list: without a key files are *moved* on the
  same file system and *copied* onto another one (as in Windows Explorer); Ctrl copies, Shift moves,
  Escape cancels. A note next to the mouse says what will happen. Dropping on the Trash moves to the
  trash. A closed folder in the tree opens when the mouse rests on it. Files can be dragged to and
  from other programs (`text/uri-list`).
- The function-key bar is hidden; the window's status line shows the selection on the left and
  messages on the right.

### Two-panel view

```
┌ File Manager - /home/ralf/Dokumente ──────────────────────────────────┐
│ File  Edit  View  Go                                             Help │
├────────────────────────────────┬──────────────────────────────────────┤
│ [/] [home] [ralf] [Dokumente]  │ [/] [media] [USB-STICK]              │  ← iconic path
├────────────────────────────────┼──────────────────────────────────────┤
│ Name ▲         Size   Modified │ Name ▲         Size   Modified       │
│ ..                             │ ..                                   │
│ ▸ Projekte     <DIR>  13.10.   │ ▸ Backup       <DIR>  01.10.         │
│   brief.odt    24 KB  12.10.   │   foto.jpg     2.1 MB 30.09.         │
├────────────────────────────────┼──────────────────────────────────────┤
│ 3 of 12 selected, 2.4 MB · 18 GB free │ 5 items · 3.2 GB free         │
├───────────────────────────────────────────────────────────────────────┤
│ F2 Rename F3 View F4 Edit F5 Copy F6 Move F7 New Folder F8 Trash F10 Quit │
└───────────────────────────────────────────────────────────────────────┘
```

- **Two panels** side by side; *View → Show Second Panel* (Ctrl+F1) switches to a single panel. The
  active panel has the active title colours in its path bar.
- **Places bar** above each panel: Home, Trash, File System, every USB stick, disk and disc (italic
  while not mounted), the network drives that are connected or saved, and *Connect…*. A click shows
  the place in that panel, mounting or connecting it first; the right mouse button offers Mount and
  Open, Unmount, Safely Remove and Format, or the network drive's Disconnect and Log In As. A server
  that Files keeps (logged in to, or added with Connect to Server) has a button of its own: a click
  reads its shares and lists them in a menu, a share chosen there connects and opens. The place
  the panel is in is pressed. The bar follows plugged-in drives every few seconds, like the tree.
- **Back, Forward, Up, Home** buttons in front of the path, in both views.
- **Iconic path** as in the CDE File Manager (dtfile): one button per folder; long paths collapse
  into "…" so the current folder stays visible. A click on its free space, or Ctrl+L, turns it into
  a text field with the path selected: type a path (`~` and relative paths work, a file opens its
  folder with the file under the cursor), Tab completes folder names, Enter goes there, Escape goes
  back. Its context menu has *Copy Path* (of the folder under the mouse) and *Edit Path* (both views).
- Context menus and drag and drop work in this view too, also between the two panels.
- **Marking is separate from the cursor**: Insert or Space marks the line and moves down, arrow keys
  keep the marks. Marked lines are bold and red. Ctrl+click and Shift+click mark with the mouse.
- **Status line per panel**: the file under the cursor or the marked files with their size, and the
  free space of the file system.
- **Function-key bar** and the usual keys:

| Key | Action |
|---|---|
| Enter, double-click | Open folder, or open file with its default application |
| Backspace, Alt+Up | Parent folder (also the Up button in front of the path bar) |
| Alt+Left / Alt+Right | Back / forward through the folders shown in the panel (Back and Forward buttons) |
| Alt+Home | Home folder (Home button) |
| Ctrl+1 / Ctrl+2 | Tree view / two panels |
| Tab | Other panel; in the tree view between tree and contents |
| Insert, Space | Mark line and move down |
| F2, Shift+F6 | Rename |
| F3 / F4 | View (default application) / edit in the Text Editor (amade-pad) |
| F5 / F6 | Copy / move to the other panel (the target can be changed) |
| F7 | New folder |
| F8, Delete | Move to trash (in the trash: delete permanently, asks first) |
| Shift+F8, Shift+Delete | Delete permanently (asks first) |
| Ctrl+H | Show hidden files |
| Ctrl+L | Type a path in the path bar (`~` and relative paths work, Tab completes) |
| Ctrl+X / Ctrl+C / Ctrl+V | Cut / copy / paste files (also with other file managers) |
| Ctrl+U / Ctrl+= | Swap panels / same folder in the other panel |
| Ctrl+A, Ctrl+Shift+A, Ctrl+I | Select all, deselect all, invert selection |
| Ctrl+Shift+C | Copy paths to the clipboard |
| Alt+Enter | Properties: type, location, size (folders counted in the background, Stop), dates, owner, permissions (the owner can change them); several files: their number and total size |
| Ctrl+R | Refresh |
| F10, Ctrl+Q | Quit |

## File operations

- **Copy and move run in the background** with a progress dialog (shown after 0.4 s) and Cancel.
- **Copies are safe**: each file is written to a hidden temporary file next to the target and renamed
  into place when complete. A cancelled or failed copy never leaves a half-written file under the
  real name, and an overwritten file is replaced in one step. Modification time and permissions are
  kept.
- **Conflicts**: folders that already exist are merged; for files the dialog shows both versions and
  offers *Overwrite*, *Overwrite All*, *Skip*, *Skip All*, *Keep Both* (`report (2).odt`) and *Cancel*.
- **Moving** within one file system is a rename; across file systems each file is copied and its
  source deleted only after the copy is complete. Skipped files stay in the source.
- **Symbolic links** are copied and deleted as links, never followed.
- Copying a folder into itself is refused; copying into the same folder makes a numbered copy.
- Devices, pipes and sockets are skipped.

## Clipboard

Cut and Copy put the files on the clipboard as `text/uri-list`, as `x-special/gnome-copied-files`
(which tells other file managers Cut from Copy) and as plain paths for text fields and terminals.
Paste reads the same formats, so files can be copied between amade-files and Nautilus, Caja, Thunar
or PCManFM. Pasting cut files moves them once; pasting copied files into their own folder makes a
numbered copy.

## Trash

*Move to Trash* follows the [freedesktop.org Trash specification](https://specifications.freedesktop.org/trash-spec/latest/),
so other desktops and `gio trash --list` see the files and can restore them:

- Files on the home file system go to `~/.local/share/Trash` (`$XDG_DATA_HOME/Trash`).
- Files on other file systems (USB sticks, other partitions) go to `$topdir/.Trash/$uid` if the
  administrator prepared a sticky `.Trash`, otherwise to `$topdir/.Trash-$uid`. They are not copied
  to the home trash, so trashing stays fast and frees the space on that device when the trash is
  emptied.
- If a file system has no usable trash (e.g. read-only), the File Manager offers to delete
  permanently.

*Go → Trash*, the Trash Can of the amadeOS front panel (`amade-files trash:`) or entering the `files`
folder of any trash shows the **trash view**: each file with the folder it came from and when it was
trashed (from its `.trashinfo`), no parent line, and *Backspace* leads back to the home folder.
*File → Restore from Trash* puts the marked files back where they came from, recreating missing
folders and refusing to replace a file that is there now; *File → Empty Trash…* deletes everything
in the trash after asking; F8 in the trash deletes the marked files for good, after asking. The
`.trashinfo` files go with their files.

## USB sticks and other drives

The tree lists the drives that can be removed: USB sticks, memory cards, external disks and discs
(`lsblk`: `RM` or `HOTPLUG` set, connected by USB, or an optical drive). Internal disks and the stick
the live system started from are left out.

- A drive that is plugged in while Files is open is **mounted at once**. One that was there before
  Files started is shown in *italics* and mounted when it is chosen or opened in the tree.
- Mounting, unmounting and switching off go through `udisksctl` (package `udisks2`), which mounts below
  `/media/USER/LABEL`. udisks lets the user of the active session do this without a password; for other
  drives the desktop's polkit agent asks.
- **Unmount** keeps the drive plugged in but unmounted; Files does not mount it again until it is chosen.
  **Safely Remove** unmounts every file system on the stick and switches it off, so that it can be
  pulled out; **Eject** opens the tray of a disc drive (`eject`). Panels that show something on the
  drive go to the home folder first. If a program still uses the drive, Files says so.
- A drive that **disappears while mounted** (pulled out, loose plug, too little power) is noticed by
  the poll of the tree: panels that showed it go to the home folder ("TOSHIBA EXT was disconnected.").
  udisks itself cleans up the stale mount. Before mounting, Files looks the drive up again, so one
  that came back as `/dev/sdc2` instead of `/dev/sdb2` (same label, file system and size) is found.
- A file system that was cut off while mounted is "dirty", and Linux refuses to mount it; the kernel's
  `ntfs3` driver reports "wrong fs type, bad option, bad superblock". When mounting fails like this on
  NTFS, FAT, exFAT or ext2/3/4, Files asks once and then checks and repairs the file system through
  udisks (`Filesystem.Repair` over D-Bus with `busctl`, so polkit asks for the password if needed;
  libblockdev runs `ntfsfix -d`, `fsck.vfat`, `fsck.exfat` or `e2fsck`) and mounts it again.

## Network drives

*Network* in the tree lists the servers that announce themselves in the network (NAS boxes, Macs and Linux
machines by mDNS; Debian trixie has no `wsdd` for WS-Discovery), the servers and shares kept from earlier, and
*Connect to Server…*. Everything goes through gvfs and its `gio` command (packages `gvfs`,
`gvfs-backends`, `gvfs-fuse`; `gio` itself is in `libglib2.0-bin`), as the user, without root or `/etc/fstab`.

- Opening a **Windows (SMB) server** lists its shares, as a guest; a server that shows them to registered
  users only asks for a login first. Shares that are not connected are in *italics*.
- Choosing a share **connects** it: with the saved login, otherwise as a guest; if the share wants a
  password, the log-in dialog asks for *registered user* or *guest*, user name, **workgroup or domain**
  (default `WORKGROUP`) and password, with *Remember password in the keyring* (gnome-keyring, through
  `secret-tool`) and *Connect again at login*. User and workgroup go into the address
  (`smb://WORKGROUP;ralf@nas/ralf`), the password to `gio mount` on its standard input when it asks,
  never on a command line. A refused password asks again.
- A connected share is an ordinary folder below `$XDG_RUNTIME_DIR/gvfs` (gvfs-fuse), so copying, drag and
  drop, the trash and opening files in other programs work as everywhere. The path bar and the title show
  `MyCloudEX2Ultra › Public` instead of that folder; gvfs shows every file there as `rwx`, so Files does
  not take them for programs.
- **Connect to Server…** (File menu, Ctrl+K, or the last entry under Network) takes SMB, NFS, WebDAV,
  WebDAV over HTTPS, FTP and SFTP, keeps a list of recent servers and can keep the server in the tree.
  Typing `smb://nas/Public`, `nfs://nas/nfs/Backup`, `davs://cloud.example.org/remote.php/dav` or
  `\\nas\Public` into the path bar (Ctrl+L) does the same. NFS, WebDAV, FTP and SFTP have no shares:
  the location itself is the entry.
- Context menu: *Connect and Open*, *Log In As…*, *Disconnect* (panels on the share go home first),
  *Copy Network Address* (`smb://mycloudex2ultra/Public/Photos`), *Forget Password*, *Remove from Network…*.
- Kept servers and shares, logins (without passwords) and recent addresses are in
  `~/.config/amadeos/files/network.conf`. *Connect again at login* writes
  `~/.config/autostart/amade-files-network.desktop`, which runs `amade-files --connect-saved` once at
  login: it connects those shares with the passwords from the keyring, without a window.

## Archives

Files reads zip, tar, tar.gz/tgz, tar.bz2, tar.xz, 7z and single files compressed with gzip, bzip2 or
xz, and writes zip, tar.gz and tar.xz, in pure Java ([Apache Commons Compress](https://commons.apache.org/proper/commons-compress/)),
so nothing has to be installed.

- **Opening** an archive (double-click, Enter) extracts it next to itself, as amadeOS has no separate
  archive program. *Extract Here* does the same for every marked archive; *Extract To…* asks for a folder.
- Extracting **never overwrites** anything. The archive is unpacked into a hidden folder first; when it is
  complete, a single top-level folder or file moves into place under its own name if that is free, and
  anything else becomes a folder named after the archive (`photos (2)` if taken). Cancelling leaves
  nothing behind.
- Entries that would land outside the target (`../`) and links that point outside it are left out; the
  status line counts them. Password-protected archives are not supported yet.
- **Compress…** packs the marked files and folders into a new archive in their folder (the home folder if
  that is not writable); the dialog asks for the name and the format, and remembers the format.

## Launch feedback

While a document's application or the Text Editor starts, the amadeOS window manager shows the busy
cursor until the new window appears (`LaunchFeedback` from amade-commons, an X11 message sent through
the foreign function API; the jar manifest grants native access).

## Security

- Files that can run a program (executable files, `.desktop`, `.sh`, `.jar`, …) are not opened
  without asking.
- File names are shown as they are; nothing is executed through a shell.

## Configuration

`~/.config/amadeos/files/files.conf` (or `$XDG_CONFIG_HOME/amadeos/files/`), readable only by the user:
hidden files, tree or two-panel view, one or two panels, and the folders of both panels when the File
Manager was closed.

## Architecture

Java 25, Swing, Guice; same structure as [amade-mail](https://github.com/amadeos-eu/amade-mail) and
[amade-pad](https://github.com/amadeos-eu/amade-pad). Theme, Motif look, start-up and XDG helpers come
from [amade-commons](https://github.com/amadeos-eu/amade-commons), so the File Manager follows the desktop
theme chosen in the Style Manager immediately.

| Package | Content |
|---|---|
| `domain` | `FileEntry`, `TrashInfo`, `SortOrder`, `SortKey`, `Side`, `FilePreferences`, `ViewMode`, `Place`, `ClipboardFiles`, `DropMode`, `Resolution`, `Progress` |
| `repository` | `PreferencesRepository` (`files.conf`) |
| `service` | `FileSystemService` (list, sub-folders and places for the tree, new folder, rename), `FileUris` (clipboard and drag formats), `PathCompletion`, `FileOperations` (copy, move, delete with progress and conflicts), `TrashService` (freedesktop trash: trash, info, restore, empty), `Opener` (default application, Text Editor), `Formats` |
| `ui.main` | `MainWindow`, `MainMenuBar`, `ContextMenus`, `DropHint`, `MainPresenter` (all behaviour, testable without Swing windows) |
| `ui.panel`, `ui.dialogs` | file panel with iconic path, `FolderTree`, `FileTransfer` and `FileDropHandler` (clipboard, drag and drop), conflict and progress dialogs |

Folders are read and operations run on virtual threads; results come back to the EDT. A listing that
arrives after the user moved on is dropped. Only one copy, move or delete runs at a time.

## Building and testing

Requirements: Java 25 JDK; `dpkg-deb` for the Debian package.

`amade-commons` is taken from JitPack. If it is checked out next to this repository
(`../amade-commons`), Gradle builds that checkout instead, so changes to both can be tested together.

```bash
./gradlew test                 # unit tests, no display needed
./gradlew run                  # start the File Manager
./gradlew run --args="/tmp /media"   # folders for the left and right panel
./gradlew deb                  # build/distributions/amade-files_0.0.0~dev.0_all.deb
./gradlew installToAmadeOs     # copy the .deb into ../amadeos/config/packages.chroot/
```

The package installs `amade-files.desktop` (`Categories=System;FileManager;`, `MimeType=inode/directory;`),
so the amadeOS front panel lists it in the File Manager drawer.

## Roadmap

- [x] Two panels, iconic path, marks, function-key bar, sorting, hidden files
- [x] Copy, move, rename, new folder with progress, cancel and conflict dialog
- [x] Freedesktop trash (home and top-directory trash), permanent delete
- [x] Trash view with restore and empty; Front Panel Trash Can integration
- [ ] Watch folders for changes (refresh automatically)
- [ ] Quick search by typing; filter (`*.jpg`)
- [ ] Tabs per panel; bookmarks; history (Alt+Left/Right)
- [x] Folder tree view (default) with context menus, drag and drop, cut/copy/paste; editable path bar
- [ ] Icon view; file type icons from the icon theme (NsCDE)
- [x] Drag and drop between panels, the tree and other programs
- [ ] Drag and drop onto the desktop and the Front Panel
- [ ] Properties (permissions, owner), Open With…, find files, compare folders
- [x] USB sticks, memory cards and discs in the tree: mount, unmount, safely remove (udisks2)
- [x] Extract (zip, tar.*, 7z, gz/bz2/xz) and compress (zip, tar.gz, tar.xz)
- [ ] Password-protected archives; browsing archives as folders; remote folders (SFTP)
- [ ] Formatting a USB stick (a disk tool)

## License

amade-files is free software, licensed under the
[European Union Public Licence v. 1.2](LICENSE) (EUPL-1.2, SPDX identifier `EUPL-1.2`), like amadeOS.

Copyright © 2026 datazuul.com and contributors.

Third-party libraries keep their licences: Guice (Apache-2.0), SLF4J (MIT), Logback (EPL-1.0 / LGPL-2.1).
