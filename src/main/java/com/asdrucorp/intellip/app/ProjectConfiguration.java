package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.language.LanguagesProvider;
import com.asdrucorp.intellip.project.DataPackScanner;
import com.asdrucorp.intellip.project.DirectoryWatcher;
import com.asdrucorp.intellip.project.FileManager;
import com.asdrucorp.intellip.project.FileWatcher;
import com.asdrucorp.intellip.project.GitInitializer;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import com.asdrucorp.intellip.project.PackLinker;
import com.asdrucorp.intellip.project.ProjectCreator;
import com.asdrucorp.intellip.project.ProjectFiles;
import com.asdrucorp.intellip.project.ProjectGenerator;
import com.asdrucorp.intellip.project.ProjectSearch;
import com.asdrucorp.intellip.project.ProjectService;
import com.asdrucorp.intellip.project.ProjectSettingsStore;
import com.asdrucorp.intellip.project.RecentFolders;
import com.asdrucorp.intellip.project.WorldLinker;
import com.asdrucorp.intellip.project.Workspace;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/** Wires the plain-Java project model ({@code project/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class ProjectConfiguration {

    @Bean
    public ProjectCreator projectCreator() {
        return new ProjectService(new ProjectGenerator(), new GitInitializer(), new PackLinker());
    }

    @Bean
    public ProjectSettingsStore projectSettingsStore() {
        return new ProjectSettingsStore();
    }

    /** The open project; its events go out as Spring application events. */
    @Bean
    public Workspace workspace(ProjectSettingsStore settings, ObjectProvider<LanguagesProvider> languages,
                               ApplicationEventPublisher events) {
        return new Workspace(settings, () -> languages.getObject().languages().game(), events::publishEvent);
    }

    @Bean
    public WorldLinker worldLinker() {
        return new WorldLinker(new PackLinker());
    }

    @Bean
    public MinecraftWorlds minecraftWorlds(IntelliPProperties properties) {
        String configured = properties.projects().minecraftDir();
        return new MinecraftWorlds(configured.isBlank() ? MinecraftWorlds.defaultGameDirectory() : Path.of(configured));
    }

    @Bean
    public ProjectFiles projectFiles(IntelliPProperties properties) {
        return new ProjectFiles(properties.explorer().exclude());
    }

    @Bean
    public ProjectSearch projectSearch(IntelliPProperties properties) {
        return new ProjectSearch(properties.explorer().exclude());
    }

    @Bean
    public FileWatcher.Factory fileWatchers() {
        return DirectoryWatcher::start;
    }

    @Bean
    public DataPackScanner dataPackScanner() {
        return new DataPackScanner();
    }

    @Bean
    public RecentFolders recentFolders(IntelliPProperties properties) {
        return new RecentFolders(properties.projects().resolvedRecentFile());
    }

    @Bean
    public FileManager fileManager() {
        return new DesktopFileManager();
    }
}
