<div align="center">

# DMS Desktop

**Preview, fast reader and notes for PDFs – right in the Linux file manager, connected to the [Document Management System](https://github.com/if23b152/document_system)**

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Swing](https://img.shields.io/badge/UI-Swing-007396)
![PDFBox](https://img.shields.io/badge/Apache%20PDFBox-3-D22128?logo=apache&logoColor=white)
![Linux](https://img.shields.io/badge/Linux-GNOME%20%C2%B7%20KDE%20%C2%B7%20Cinnamon-FCC624?logo=linux&logoColor=black)
[![CI](https://github.com/if23b152/dms-desktop/actions/workflows/ci.yml/badge.svg)](https://github.com/if23b152/dms-desktop/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-green)](LICENSE)

</div>

---

Right-click a PDF in Nautilus, Dolphin or Nemo and get a **preview**, a **fast reader**, **notes** and **open in DMS**. Everything works offline on the local file; with a personal access token the client finds the file in the DMS by its content hash, uploads it on request and keeps your notes in sync with the comments there.

## Contents

- [Features](#features)
- [Install](#install)
- [Connect to the DMS](#connect-to-the-dms)
- [Notes in the DMS](#notes-in-the-dms)
- [Where data is stored](#where-data-is-stored)
- [Troubleshooting](#troubleshooting)
- [Development](#development)
- [Roadmap](#roadmap)
- [License](#license)

| Preview | Fast reader |
|---|---|
| ![Preview window](docs/preview.png) | ![Fast reader](docs/reader.png) |

## Features

| | |
|---|---|
| **Preview** | the first pages of the PDF, the first line of your note as a yellow strip, buttons for the other actions |
| **Fast reader** | RSVP speed reading directly on the local PDF: highlighted focus letter, 100–1000 wpm, pauses at punctuation, position remembered per document |
| **Notes** | one note per document with autosave; it follows the file when it is renamed or moved (keyed by the SHA-256 of the content). *Share to DMS* turns it into a comment on the DMS document that stays in sync |
| **Open in DMS** | finds the file in the DMS by its content hash and opens its page in the browser; if it is not there yet, offers to upload it |

Keys in the fast reader: `Space` start/pause · `←` `→` step · `↑` `↓` speed · `Home` restart · `Esc` close.

## Install

Requirements: Linux with a graphical desktop and **Java 21 or newer** (`sudo apt install openjdk-21-jre`, `sudo dnf install java-21-openjdk` or `sudo pacman -S jre21-openjdk`).

Download `dms-desktop-<version>.tar.gz` from the [latest release](https://github.com/if23b152/dms-desktop/releases), then:

```bash
tar xzf dms-desktop-*.tar.gz
cd dms-desktop-*/
./install.sh
```

Or from source – the script then builds the jar with the included Maven wrapper:

```bash
git clone https://github.com/if23b152/dms-desktop.git
cd dms-desktop
./install.sh
```

No root needed: the program goes to `~/.local/lib/dms-desktop`, the command `dms-desktop` to `~/.local/bin`.

| File manager | Where the actions appear |
|---|---|
| GNOME Files (Nautilus) | right-click → **Scripts → Document System** |
| Dolphin (KDE) | right-click → **Document System** |
| Nemo (Cinnamon) | right-click → **Document System: …** |
| any other (Thunar, Caja, PCManFM …) | right-click → **Open With → Document System** (preview) |

The app also appears in the application menu; started from there it asks for a PDF.

```bash
./install.sh --uninstall   # removes the program, keeps notes and settings
```

## Connect to the DMS

*Open in DMS* and *Share to DMS* need a personal access token of your DMS account:

1. Log in to the DMS web UI, open the browser console (`F12`) on that page and create a token – the secret is shown **once**:

   ```js
   fetch('/api/tokens', { method: 'POST', headers: { 'Content-Type': 'application/json' },
     body: JSON.stringify({ name: 'Laptop', validDays: 90 }) }).then(r => r.json()).then(t => console.log(t.secret))
   ```

2. Run `dms-desktop connect` (or just use *Open in DMS* – the dialog appears when no token is saved), enter the DMS address (default `http://localhost:8080`) and paste the token.

The connection is tested before anything is saved. The token is stored in the **desktop keyring** (GNOME Keyring, KWallet …) when `secret-tool` is installed (`sudo apt install libsecret-tools`); otherwise in `~/.config/dms-desktop/token`, readable only by you. *Remove token* in the same dialog deletes it. Revoke it in the DMS when a device is lost.

## Notes in the DMS

A note is local until you click **Share to DMS**. It is then posted as a comment on the matching DMS document (the document is uploaded first if you agree) and the two stay linked:

| Situation | What happens |
|---|---|
| you edit the note | the comment is updated after the autosave |
| the comment was edited in the web UI | the note takes the new text when it is opened |
| both were changed differently | you choose which version to keep |
| the comment was deleted in the DMS | the link is removed, the note stays local |

The rule compares both sides with the text they last agreed on, so it does not depend on clocks. Other comments on the document are listed below the note. Deleting the note locally keeps the DMS comment.

## Where data is stored

| What | Where |
|---|---|
| settings (DMS address, reader speed) | `~/.config/dms-desktop/settings.json` |
| access token (without keyring) | `~/.config/dms-desktop/token` |
| notes, one file per document | `~/.local/share/dms-desktop/notes/<sha256>.json` |
| reader position | `~/.local/share/dms-desktop/reader-progress.json` |

`XDG_CONFIG_HOME` and `XDG_DATA_HOME` are respected.

## Troubleshooting

| Problem | Fix |
|---|---|
| no *Scripts* entry in GNOME Files | restart it once: `nautilus -q` |
| the Dolphin entry is missing | Dolphin only runs executable service menus: `chmod +x ~/.local/share/kio/servicemenus/dms-desktop.desktop`, then reopen Dolphin |
| `dms-desktop: command not found` | `~/.local/bin` is not on your `PATH` – log out and in again, or call `~/.local/bin/dms-desktop` |
| *The access token was rejected* | the token expired or was revoked; the client forgets it – create a new one and run `dms-desktop connect` |
| *is not reachable* | check the DMS address in `dms-desktop connect`; it is the address of the web UI (default `http://localhost:8080`), not of the REST server |
| *No text found – scanned PDF?* | the PDF has no text layer; the fast reader needs text (OCR text from the DMS is on the roadmap) |
| which version is installed? | `dms-desktop --version` |

## Development

```bash
./mvnw package                                          # unit tests + target/dms-desktop.jar
java -jar target/dms-desktop.jar preview samples/sample.pdf
java -jar target/dms-desktop.jar reader  samples/sample.pdf
java -jar target/dms-desktop.jar notes   samples/sample.pdf
java -jar target/dms-desktop.jar open    samples/sample.pdf
java -jar target/dms-desktop.jar connect
```

```text
├── src/main/java/dms/desktop/
│   ├── Main.java          command line entry point
│   ├── core/              settings, file key, notes, sync rule, reader timing, PDF text, DMS client, token store
│   └── ui/                Swing windows: preview, fast reader, notes, connect, open in DMS
├── src/test/java/         JUnit tests; the sync flow runs against an in-memory fake DMS
├── linux/                 .desktop file, Dolphin service menu, Nemo action template
├── install.sh             install / uninstall for the current user
└── samples/sample.pdf     small PDF to try the windows
```

A release is made by setting the version in `pom.xml`, adding `docs/releases/<version>.md` and pushing the tag `v<version>`: the release workflow builds, tests and installs the package before it publishes it (`0.x` versions as pre-release).

The CI runs the unit tests, lints `install.sh` and the desktop file, installs into a fresh home directory, opens every window on a virtual X display and checks that uninstalling keeps the notes.

## History

This client started as a Windows Explorer integration in C#/.NET inside the document system repository. It was moved here with its history and rewritten in Java for Linux; the Windows version is kept under the tag [`windows-prototype`](https://github.com/if23b152/dms-desktop/tree/windows-prototype).

## Roadmap

1. ✅ Preview, fast reader, notes, open in DMS, file manager integration
2. Page in the DMS web UI to create tokens
3. Fast reader and notes on the OCR text of scanned PDFs (from the DMS worker)
4. Packages (Flatpak / .deb)

## License

[MIT](LICENSE)
