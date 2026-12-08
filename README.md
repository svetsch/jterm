# jterm

Connection manager for Windows, built with OpenJFX 21.0.12. Each saved profile opens either:

- **in a jterm terminal tab**, with no PuTTY needed. Supports SSH, Telnet, Rlogin, Raw and Serial.
- **in a PuTTY window**. Supports every PuTTY 0.84 connection type and option.

![jterm main window: profile groups, an SSH terminal tab and the remote file panel](docs/screenshots/main-window.png)

![Editing a profile: options left empty are inherited from its groups](docs/screenshots/edit-profile.png)

## Download

Each [release](https://github.com/svetsch/jterm/releases) has these files:

- `jterm-<version>-windows-x64.msi`: an installer. It installs per user, with a Start-menu entry and a desktop shortcut, and needs no administrator rights.
- `jterm-<version>-windows-x64.zip`: the same app as a folder. Unzip it and run `jterm\jterm.exe`.
- `jterm-<version>.jar`: the runnable jar, for a machine with Java 21 (`java -jar jterm-<version>.jar`).
- `SHA256SUMS.txt`: the checksum of each file.

The installer and the zip include their own Java runtime.

The [Release workflow](.github/workflows/release.yml) builds the release files on GitHub Actions. To publish a version:

1. Set the version in `pom.xml`, in both `<version>` and `native.version`.
2. Commit, then push a tag that matches it:

   ```powershell
   git tag -a v1.2.0 -m "jterm 1.2.0"; git push origin v1.2.0
   ```

The workflow runs the tests, builds the files and attaches them to the GitHub release of that tag. It creates the release if there isn't one. It stops if the tag does not match the pom version. You can also run it by hand under **Actions › Release › Run workflow**. That only builds the files and offers them as a download from the run; nothing is published.

## Build and run

Requires JDK 21 and Maven.

```powershell
mvn javafx:run
```

```powershell
mvn package; java -jar target\jterm.jar
```

## Native executable

```powershell
mvn -Pnative package
```

The `native` profile runs `jpackage` from the JDK and produces two outputs:

- `target\dist\jterm\jterm.exe`: a self-contained app folder (about 100 MB). It has its own trimmed Java runtime, so it runs on machines without Java.
- `target\dist\jterm-1.3.2-windows-x64.zip`: the same folder, zipped for distribution.

To build a Windows installer instead (Start-menu entry, desktop shortcut, per-user install), install the [WiX Toolset](https://wixtoolset.org/) and run:

```powershell
mvn -Pnative package "-Djpackage.type=msi"
```

Use `-Djpackage.type=exe` for a `.exe` installer instead. The installer version comes from the `native.version` property in `pom.xml`. The modules in the bundled runtime are listed in `native.modules`.

## Data

| What | Where |
|---|---|
| Profiles, groups, users, passwords, commands | `%APPDATA%\jterm\profiles.vault`: one file encrypted with your **master password** (PBKDF2-SHA256 600k → AES-256-GCM). If you lose the password, the profiles cannot be recovered. |
| Host keys accepted in terminal tabs | `%APPDATA%\jterm\known_hosts` |
| Settings | `%APPDATA%\jterm\settings.json` |

To use another data folder, start jterm with `-Djterm.home=<dir>`.

## Profiles

Double-click a profile (or select it and press Enter) to connect. To change a profile or a group, select it and press **F2**, or use **Profile › Edit...** or right-click › **Edit...**: it opens in a dialog, and **Save** stores it. **New profile**, **New group** and **Duplicate** (in the **File** and **Profile** menus and the right-click menu) open the same dialog; nothing is created if you cancel. The tab bar only holds connections, and the window has no toolbar: every action is in the menus.

- **Session**: connection type (SSH, bare ssh-connection, Telnet, Rlogin, SUPDUP, Raw, Serial), host, port and user. A *base PuTTY session* can be loaded first, so a profile inherits its colours, fonts and other settings.
- **Authentication**: password, private key (.ppk/OpenSSH), certificate, Pageant, keyboard-interactive, TIS, GSSAPI/Kerberos (auth, kex, delegation), username changes, bypass auth, no-trivial-auth, auth plugin.
- **SSH**: protocol version, IPv4/IPv6, compression, connection sharing, pty, `-N`, remote command, agent and X11 forwarding, L/R/D tunnels, logical host name, pinned host keys.
- **Proxy / jump host**: SOCKS4/5, HTTP, Telnet, Local command, and the three SSH proxy types. The jump host can be *another profile*, which allows multi-hop.
- **Terminal & commands**: open mode, sudo password, terminal type, charset, keep-alive and anti-idle (see [Keeping connections open](#keeping-connections-open)), and per-profile predefined commands.
- **Logging & advanced**: session log, pre-connect command, `-restrict-acl`, `-v`, extra arguments.

## Groups and inheritance

Profiles are organised in a tree of groups (**File › New group**, Ctrl+Shift+G). Drag profiles and groups in the tree to move them, or choose the group in the **Session** tab. Deleting a group moves its content to the parent group.

A group has the same tabs as a profile, and **every option set in a group is the default of the profiles and sub-groups inside it**:

- An option left empty in a profile is inherited from its group, then from that group's parent, and so on. Empty fields show the value they inherit in grey (*inherited: 2222*), and lists show *Inherited: Yes*.
- Setting an option in the profile overrides the inherited value. Clear the field, or pick the first entry of the list, to inherit again.
- Commands add up: a terminal tab offers the profile's commands, those of its groups, and the global commands.
- Name, notes and group are never inherited.
- Tunnels and accepted host keys set in a profile replace the inherited ones.

The tree shows how many settings each group defines; hover a group to list them. **Export as PuTTY saved session** and the PuTTY command line include the inherited options.

## Saved users

**Tools › Users** (or the **Users...** button in the Session tab) keeps a list of users. Each user has a user name, password, sudo password, private key and certificate.

Select a user in a profile or a group (**Saved user**, Session tab) instead of typing the credentials again:

- A user selected in a group applies to every profile inside it.
- A profile or group that selects a user takes all its credentials from that user. Credentials set higher up in the tree are not mixed in, so a sudo password from another user never leaks in.
- Credentials typed in the profile itself still override the user's.

Users are stored in the encrypted vault with the profiles. Removing a user clears it from the profiles and groups that selected it.

The password fields (login, proxy and sudo) have a **Show** button that displays the password in clear text. They are masked again when you switch to another profile.

## Appearance

**Settings** sets the application-wide appearance:

- **Application theme**: *Light*, *Dark*, or *Follow Windows* (uses the Windows app mode).
- **Default terminal look**: colour scheme, font and font size, with a live preview.

Each profile can override the terminal look in its **Terminal & commands** tab:

- its own colour scheme;
- custom text and background colours;
- its own font and size.

Values left empty or set to 0 use the application defaults.

Built-in colour schemes: Campbell, PuTTY, Solarized Dark/Light, Dracula, Monokai, Nord, Gruvbox Dark, One Dark, Tango Light/Dark, Paper, Retro Green, Retro Amber. Appearance changes apply to newly opened tabs and reconnections.

## Layout

The left column holds the profile list and, under it, the file panel of the selected connection tab. Drag the divider between them to resize.

- **View › Collapse side bar** (Ctrl+Shift+L), or the **«** button next to the search field, folds the whole left column into a thin strip. Click the strip or its **»** button, or press Ctrl+Shift+L again, to bring it back at the same width.
- **View › Profile list** (Ctrl+Shift+B) shows or hides the profile list. Ctrl+Shift+F opens it again on the search field.
- The file panel follows the selected tab. It shows the files of the selected SSH connection, and closes when another kind of tab is selected, when the connection is disconnected, or when its tab is closed. **View › File panel** (Ctrl+Shift+E) hides or shows it meanwhile.

With both hidden, the terminals use the whole width. jterm remembers the layout.

### Split view

To see several connections at once, split the tab area into panes, side by side or one above the other:

- Right-click a tab › **Split view › Split right** or **Split down** moves it to a new pane to the right of its pane or under it. **Move to next pane** moves it to an existing pane.
- **View › Tile all connections** (Ctrl+Shift+T) gives each connection its own pane, in a grid.
- **View › Merge all panes** (Ctrl+Shift+M) puts every tab back in one pane.
- **View › Next pane** (F6) moves the keyboard focus to the next pane.

New connections open in the active pane: the one last clicked, outlined in blue. The file panel and the status bar follow the selected tab of the active pane. A pane goes away when its last tab is closed. Drag the dividers between panes to resize them.

### Host statistics

**View › Host statistics** (also in **File › Settings...**) shows a small widget with the CPU, memory and root disk use, and the disk (IO) and network transfer rates of the host. Hover over it for details: I/O wait, load average, sizes. It can be shown:

- **In the connection toolbar** of every SSH tab, so each pane of a split view shows its own host. In a narrow pane the widget drops the rates, then the meters, to stay visible; the tooltip keeps every value;
- **In the status bar**, for the selected tab of the active pane;
- or not at all (**Off**, the default).

It works for SSH connections to Linux hosts. jterm runs one small `sh` loop on the host that reads `/proc` and `df` every few seconds (**Refresh every** in Settings). The loop runs in a channel of the tab's connection, so there is no second login, and it stops when the connection closes. On hosts without `/proc` the widget shows "Host stats n/a".

## Remote files

The file panel under the profile list shows the files of the selected SSH connection tab. It opens as soon as an SSH connection starts, switches when you select another connection tab, and closes when the connection ends or its tab is closed. Each tab keeps its own folder. The panel reuses the tab's connection, so there is no second login, and it works through jump hosts.

- **Browsing:** double-click a folder to open it; **↑** goes to the parent, **⌂** to the home folder; you can also type a path. Double-clicking a file opens a local copy with its Windows program. Changes to that copy are not uploaded.
- **Upload:** drop files or folders from Windows Explorer onto the panel, or onto a folder in it, or use **Upload...**.
- **Download:** drag files or folders out of the panel to Explorer or the desktop, or use **Download...**.
  - Dragging out downloads the selection first, and the window waits until it is done.
  - Selections over 200 MB must use **Download...**.
- **Right-click** a file or folder to rename, delete, create a folder or copy its path.
- Transfers show their progress and can be cancelled.

jterm uses SFTP. When the server has no SFTP subsystem, it falls back to scp for transfers, and to `ls`, `mkdir`, `rm` and `mv` for browsing. The status line shows which one is in use.

## Connection tabs

Drag connection tabs to reorder them. Right-click a tab for:

- **Commands**: the profile's, its groups' and the global predefined commands;
- **Duplicate connection**: opens a second connection with the same profile, right after the tab;
- **Split view**: split right or down, move to the next pane, tile all connections, merge all panes (see [Split view](#split-view));
- **Restart connection** (closes the connection and opens it again), or **Reconnect** when it is closed;
- **Disconnect**;
- **Close** and **Close other connections**.

## Keeping connections open

The **Keep the connection open** section of a profile's (or group's) **Terminal & commands** tab has two settings. Profiles inherit them from their groups.

- **Keep-alive (s)**, 30 by default: the seconds between keep-alive packets. They stop firewalls, NAT routers and VPNs from dropping a connection that has been idle for a while. The packets depend on the protocol:
  - SSH sends keep-alive messages. The connection is closed only after 3 of them go unanswered, so a short network stall does not end the session.
  - Telnet sends a Telnet NOP, which servers ignore.
  - Rlogin and Raw turn on TCP keep-alive.
  - PuTTY mode passes the value as PuTTY's *Seconds between keepalives*, but only when the profile or a group sets it. Otherwise the base session's or PuTTY's own setting applies.
  - 0 turns keep-alive off.
- **Send when idle after (s)** and **Text sent when idle** (anti-idle, built-in terminal only, off by default): after that many seconds without typing, the terminal sends the text, then again after each further idle period. Use it for servers that log idle sessions out. The text is typed into whatever runs in the terminal, and accepts the escapes `\r` (Enter), `\n`, `\t`, `\0`, `\e` (Esc) and `\xHH`. Empty means a NUL character, which shells ignore. A shell's `TMOUT` is only reset by a whole command line: use `\r`, which prints a new prompt.

## Copy and paste

By default jterm terminals copy and paste like xterm:

- **Selecting text copies it.** Drag to select, double-click to select a word, or triple-click to select a line. The selection goes to the Windows clipboard, because Windows has no separate X11 selection.
- **Middle click pastes.**

In **Settings** you can switch off copy-on-select and choose which click pastes:

- **Middle click** (xterm);
- **Right click** (PuTTY; Shift+right click still opens the context menu);
- **Context menu only**.

Each profile can override both settings in its **Terminal & commands** tab. When a program uses the mouse (vim, htop, mc…), hold **Shift** to select or paste.

From the keyboard, **Ctrl+Shift+C** copies the selection and **Ctrl+Shift+V** pastes. As in PuTTY, every **Ctrl+letter** goes to the server: Ctrl+C interrupts (`top`, `ping`…), Ctrl+D ends input, Ctrl+Z suspends, Ctrl+L clears the screen, Ctrl+F moves forward. The terminal's own **Clear Buffer** and **Find** are in its context menu.

## About

**Help › About** shows the version, git commit (with `-dirty` if built with uncommitted changes), branch, commit and build times, and the Java/JavaFX versions. These values are captured at build time by `git-commit-id-maven-plugin`.

## Predefined commands and sudo

You can define commands per profile, or globally (**Tools › Global commands**). Send them from the **Commands** submenu of a connection tab's right-click menu. Commands marked **Show as a button** also get a button in the tab's toolbar.

A command marked **Auto password** arms a one-shot watcher: the next password prompt that appears within the timeout gets the profile's sudo password (or its login password) followed by Enter. The prompt pattern is a regex; the default matches `[sudo] password for …:` and `Password:`.

Mark a command **Show as a button** to also get a button for it in the terminal tabs' toolbar. **Add sudo template** creates such a button: it types `sudo `, lets you finish the command, and answers the prompt automatically.

The password is only ever sent in answer to a matching prompt, never typed on demand.

## PuTTY mode details

- The password reaches PuTTY through a temporary `-pwfile`. The file is deleted after 20 s, and the password never appears on the command line.
- Some settings can only be given to PuTTY through a saved session: proxy, GSSAPI, keyboard-interactive and jump-host profiles. jterm writes these into PuTTY saved sessions named `jterm - <profile> [id]`. **Tools › Remove generated PuTTY sessions** deletes them.
- **File › Import PuTTY sessions** creates profiles from your existing saved sessions, in a group named *Imported*. **Profile › Export as PuTTY saved session** does the reverse.

## Limits of the built-in terminal

The built-in terminal does not support SUPDUP or bare ssh-connection (these fall back to PuTTY automatically). It also does not support dynamic (`-D`) forwarding, detached certificates, SSH-1, or the Telnet / SSH-exec proxy types. Use PuTTY mode for these.
