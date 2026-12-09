package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.minecraft.MinecraftDataService;
import com.asdrucorp.intellip.presenter.Workers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The executors presenters run background work on, named by {@link Workers}. Each is shut down when the context
 * closes: no new tasks start, running ones are not interrupted (a git command finishes rather than being cut off).
 * {@code shutdown}, not the inferred {@code close}, because {@code close} waits for running tasks and could hold up
 * the exit.
 */
@Configuration(proxyBeanMethods = false)
public class ExecutorConfiguration {

    @Bean(name = Workers.BACKGROUND, destroyMethod = "shutdown")
    public ExecutorService backgroundExecutor() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("background-", 0).factory());
    }

    @Bean(name = Workers.GIT, destroyMethod = "shutdown")
    public ExecutorService gitExecutor() {
        return singleThread("git");
    }

    @Bean(name = Workers.PROJECT_FILES, destroyMethod = "shutdown")
    public ExecutorService projectFilesExecutor() {
        return singleThread("project-files");
    }

    @Bean(name = Workers.SEARCH, destroyMethod = "shutdown")
    public ExecutorService searchExecutor() {
        return singleThread("project-search");
    }

    @Bean(name = Workers.SOUNDS, destroyMethod = "shutdown")
    public ExecutorService soundsExecutor() {
        return singleThread("sounds-json");
    }

    @Bean(name = Workers.VANILLA_FILES, destroyMethod = "shutdown")
    public ExecutorService vanillaFilesExecutor() {
        return singleThread("vanilla-files");
    }

    /** One thread: Minecraft version loads, one after another (a superseded request then publishes nothing). */
    @Bean(name = MinecraftDataService.WORKER, destroyMethod = "shutdown")
    public ExecutorService minecraftDataExecutor() {
        return singleThread("minecraft-data");
    }

    private static ExecutorService singleThread(String name) {
        return Executors.newSingleThreadExecutor(Thread.ofPlatform().name(name).daemon(true).factory());
    }
}
