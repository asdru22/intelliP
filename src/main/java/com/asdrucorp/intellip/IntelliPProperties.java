package com.asdrucorp.intellip;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** All {@code intellip.*} configuration. Defaults live here; overrides go in {@code application.yml} or the command line. */
@ConfigurationProperties("intellip")
public record IntelliPProperties(@DefaultValue Minecraft minecraft, @DefaultValue Ui ui, @DefaultValue Projects projects,
                                 @DefaultValue Explorer explorer, @DefaultValue Console console,
                                 @DefaultValue Misode misode, @DefaultValue Blockbench blockbench,
                                 @DefaultValue Updates updates) {

    /**
     * @param version         {@code latest-release}, {@code latest-snapshot} or an explicit id such as {@code 1.21.10}
     * @param autoGenerate    download the server jar and run the data generator on startup
     * @param cacheDir        where server jars and generated reports are kept; blank means {@code ~/.intellip/minecraft}
     * @param javaExecutable  java binary used for the data generator; blank means the JVM running the IDE
     * @param generatorTimeout maximum time the data generator may run
     */
    public record Minecraft(
            @DefaultValue("latest-release") String version,
            @DefaultValue("true") boolean autoGenerate,
            @DefaultValue("") String cacheDir,
            @DefaultValue("") String javaExecutable,
            @DefaultValue("5m") Duration generatorTimeout,
            @DefaultValue("true") boolean clientJar) {

        public Path resolvedCacheDir() {
            return cacheDir.isBlank()
                    ? Path.of(System.getProperty("user.home"), ".intellip", "minecraft")
                    : Path.of(cacheDir);
        }
    }

    /**
     * Defaults for the settings the user changes in the Settings tab; what the user picked there wins.
     *
     * @param theme        {@code darcula}, {@code intellij-dark} or {@code intellij}
     * @param treeIndent   how far each level of the project tree is indented, in pixels
     * @param wordWrap     wrap long lines in the editor
     * @param settingsFile where the Settings tab keeps its values; blank means {@code ~/.intellip/settings.json}
     */
    public record Ui(@DefaultValue("darcula") String theme, @DefaultValue("18") int treeIndent,
                     @DefaultValue("false") boolean wordWrap, @DefaultValue("") String settingsFile) {

        public Path resolvedSettingsFile() {
            return settingsFile.isBlank()
                    ? Path.of(System.getProperty("user.home"), ".intellip", "settings.json")
                    : Path.of(settingsFile);
        }
    }

    /**
     * @param location     default parent folder for new projects; blank means {@code ~/Documents/GitHub} if it
     *                     exists, otherwise {@code ~/IntelliPProjects}
     * @param minecraftDir Minecraft game directory whose worlds are offered as test worlds; blank means the
     *                     vanilla launcher's default for this OS
     * @param reopenLast   open the most recently opened folder on startup
     * @param recentFile   where the recently opened folders are kept; blank means {@code ~/.intellip/recent-folders.json}
     */
    public record Projects(@DefaultValue("") String location, @DefaultValue("") String minecraftDir,
                           @DefaultValue("true") boolean reopenLast, @DefaultValue("") String recentFile) {

        public Path resolvedRecentFile() {
            return recentFile.isBlank()
                    ? Path.of(System.getProperty("user.home"), ".intellip", "recent-folders.json")
                    : Path.of(recentFile);
        }

        public Path resolvedLocation() {
            if (!location.isBlank()) {
                return Path.of(location);
            }
            Path home = Path.of(System.getProperty("user.home"));
            Path github = home.resolve("Documents").resolve("GitHub");
            return Files.isDirectory(github) ? github : home.resolve("IntelliPProjects");
        }
    }

    /**
     * @param exclude  file and folder names never shown in the project tree
     * @param packTabs show each pack of a project (data pack, resource pack) as its own tab in the project tree
     */
    public record Explorer(@DefaultValue({".git", ".intellip", ".DS_Store", "Thumbs.db", "desktop.ini"}) List<String> exclude,
                           @DefaultValue("true") boolean packTabs) {
    }

    /**
     * The Minecraft log console, a bottom tool window that follows the game's {@code logs/latest.log}.
     *
     * @param enabled         follow the log at all
     * @param logFile         the log to follow; blank means {@code logs/latest.log} in the game directory
     *                        ({@code intellip.projects.minecraft-dir})
     * @param maxEntries      how many log entries the console keeps
     * @param revealOnSession open the console when a running game is detected
     * @param idleAfter       a log not written for this long counts as a game that is no longer running
     */
    public record Console(@DefaultValue("true") boolean enabled, @DefaultValue("") String logFile,
                          @DefaultValue("5000") int maxEntries, @DefaultValue("true") boolean revealOnSession,
                          @DefaultValue("30m") Duration idleAfter) {

        public Path resolvedLogFile(Path gameDirectory) {
            return logFile.isBlank() ? gameDirectory.resolve("logs").resolve("latest.log") : Path.of(logFile);
        }
    }

    /**
     * misode (misode.github.io), the community generator site, shown next to the editor for JSON files it has a
     * generator for.
     *
     * @param enabled    offer the Text / Split / misode switch at all
     * @param url        misode's address
     * @param configUrl  misode's generator list ({@code src/config.json} of its repository)
     * @param browserDir where the embedded browser engine is installed (downloaded on first use) and keeps its
     *                   profile; blank means {@code ~/.intellip/jcef}
     * @param mirrorProject copy the open folder's packs into a misode project; off removes the copies
     */
    public record Misode(@DefaultValue("true") boolean enabled,
                         @DefaultValue("https://misode.github.io") String url,
                         @DefaultValue("https://raw.githubusercontent.com/misode/misode.github.io/master/src/config.json") String configUrl,
                         @DefaultValue("") String browserDir,
                         @DefaultValue("true") boolean mirrorProject) {

        public Path resolvedBrowserDir() {
            return browserDir.isBlank()
                    ? Path.of(System.getProperty("user.home"), ".intellip", "jcef")
                    : Path.of(browserDir);
        }
    }

    /**
     * Blockbench's web app, the 3D model editor, shown next to the editor for resource pack models
     * ({@code assets/<ns>/models/**.json}). It runs in misode's browser engine ({@code intellip.misode.browser-dir}).
     *
     * @param enabled offer the Text / Split / Blockbench switch at all
     * @param url     Blockbench's web app
     */
    public record Blockbench(@DefaultValue("true") boolean enabled,
                             @DefaultValue("https://web.blockbench.net") String url) {
    }

    /**
     * The updater: looks for a newer installer among the repository's GitHub releases.
     *
     * @param enabled       offer updates at all (Help → Check for Updates… then only says so)
     * @param repository    the GitHub repository whose releases carry the installer, {@code owner/name}
     * @param checkInterval the startup check runs at most this often
     * @param directory     where installers are downloaded; blank means {@code ~/.intellip/updates}
     */
    public record Updates(@DefaultValue("true") boolean enabled,
                          @DefaultValue("asdru22/intelliP") String repository,
                          @DefaultValue("24h") Duration checkInterval,
                          @DefaultValue("") String directory) {

        public Path resolvedDirectory() {
            return directory.isBlank()
                    ? Path.of(System.getProperty("user.home"), ".intellip", "updates")
                    : Path.of(directory);
        }
    }
}
