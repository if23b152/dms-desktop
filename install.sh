#!/bin/sh
# Installs dms-desktop for the current user (no root needed) and adds it to the file managers:
#   Nautilus (GNOME), Dolphin (KDE), Nemo (Cinnamon) and "Open with" in all of them.
#
#   ./install.sh               build (if needed) and install
#   ./install.sh --uninstall   remove everything again (notes and settings are kept)
set -eu

APP=dms-desktop
DATA_HOME=${XDG_DATA_HOME:-$HOME/.local/share}
BIN_DIR=$HOME/.local/bin
LIB_DIR=$HOME/.local/lib/$APP   # program only; notes live in $DATA_HOME/$APP
BIN=$BIN_DIR/$APP
HERE=$(cd "$(dirname "$0")" && pwd)

APPLICATIONS=$DATA_HOME/applications
DOLPHIN=$DATA_HOME/kio/servicemenus
NAUTILUS="$DATA_HOME/nautilus/scripts/Document System"
NEMO=$DATA_HOME/nemo/actions

say() { printf '%s\n' "$*"; }

uninstall() {
    rm -f "$BIN" "$APPLICATIONS/$APP.desktop" "$DOLPHIN/$APP.desktop" "$NEMO"/$APP-*.nemo_action
    rm -rf "$LIB_DIR" "$NAUTILUS"
    command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$APPLICATIONS" || true
    say "Removed. Notes and settings are still in ${XDG_CONFIG_HOME:-$HOME/.config}/$APP and $DATA_HOME/$APP."
}

if [ "${1:-}" = "--uninstall" ]; then
    uninstall
    exit 0
fi

# --- Java 21 or newer -------------------------------------------------------
if ! command -v java >/dev/null 2>&1; then
    say "Java 21 or newer is needed, e.g.:"
    say "  Debian/Ubuntu: sudo apt install openjdk-21-jre"
    say "  Fedora:        sudo dnf install java-21-openjdk"
    say "  Arch:          sudo pacman -S jre21-openjdk"
    exit 1
fi
JAVA_MAJOR=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.specification.version = //p' | cut -d. -f1)
if [ "${JAVA_MAJOR:-0}" -lt 21 ]; then
    say "Java $JAVA_MAJOR found, but 21 or newer is needed."
    exit 1
fi

# --- build -------------------------------------------------------------------
JAR=$HERE/target/$APP.jar
if [ ! -f "$JAR" ]; then
    say "Building…"
    (cd "$HERE" && ./mvnw -q -B package -DskipTests)
fi

# --- install -----------------------------------------------------------------
mkdir -p "$BIN_DIR" "$LIB_DIR" "$APPLICATIONS" "$DOLPHIN" "$NAUTILUS" "$NEMO"
cp "$JAR" "$LIB_DIR/$APP.jar"

cat > "$BIN" <<EOF
#!/bin/sh
# GTK look where available; Swing falls back to its own look otherwise
exec java -Dawt.useSystemAAFontSettings=on -Dswing.aatext=true -jar "$LIB_DIR/$APP.jar" "\$@"
EOF
chmod 755 "$BIN"

# Desktop files call the launcher by absolute path: ~/.local/bin is not on PATH in every session
sed "s|^Exec=$APP |Exec=$BIN |" "$HERE/linux/$APP.desktop" > "$APPLICATIONS/$APP.desktop"
sed "s|^Exec=$APP |Exec=$BIN |" "$HERE/linux/dolphin-servicemenu.desktop" > "$DOLPHIN/$APP.desktop"
chmod 755 "$DOLPHIN/$APP.desktop"   # KDE 6 only runs service menus that are executable

for entry in "preview:Preview" "reader:Fast reader" "notes:Notes" "open:Open in DMS"; do
    command=${entry%%:*}
    name=${entry#*:}

    # Nautilus: Scripts → Document System → <name>; selected files arrive as arguments
    cat > "$NAUTILUS/$name" <<EOF
#!/bin/sh
for f in "\$@"; do "$BIN" $command "\$f" & done
EOF
    chmod 755 "$NAUTILUS/$name"

    sed -e "s|@NAME@|$name|" -e "s|@COMMAND@|$command|" -e "s|^Exec=$APP |Exec=$BIN |" \
        "$HERE/linux/nemo.nemo_action.in" > "$NEMO/$APP-$command.nemo_action"
done

command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$APPLICATIONS" || true

say "Installed $BIN"
say ""
say "Right-click a PDF:"
say "  GNOME Files (Nautilus): Scripts → Document System"
say "  Dolphin (KDE):          Document System"
say "  Nemo (Cinnamon):        Document System: …"
say "  every file manager:     Open With → Document System"
say ""
say "Connect to the DMS once with: $APP connect"
case ":$PATH:" in
    *":$BIN_DIR:"*) ;;
    *) say "Note: $BIN_DIR is not on your PATH – call $BIN or add it to PATH." ;;
esac
