package dms.desktop.core;

import com.fasterxml.jackson.core.type.TypeReference;

/**
 * User settings, stored as {@code settings.json} in the config folder.
 *
 * @param dmsUrl    web UI of the document system (docker compose default)
 * @param readerWpm default speed of the fast reader in words per minute
 */
public record Settings(String dmsUrl, int readerWpm) {

    public static final Settings DEFAULT = new Settings("http://localhost:8080", 300);

    public Settings {
        dmsUrl = dmsUrl == null || dmsUrl.isBlank() ? DEFAULT.dmsUrl : dmsUrl.strip();
        readerWpm = readerWpm <= 0 ? DEFAULT.readerWpm : Rsvp.clampWpm(readerWpm);
    }

    public static Settings load(AppDirs dirs) {
        return AppDirs.readJson(dirs.config("settings.json"), new TypeReference<>() { }, () -> DEFAULT);
    }

    public void save(AppDirs dirs) {
        AppDirs.writeJson(dirs.config("settings.json"), this);
    }

    public Settings withDmsUrl(String url) {
        return new Settings(url, readerWpm);
    }

    public Settings withReaderWpm(int wpm) {
        return new Settings(dmsUrl, wpm);
    }
}
