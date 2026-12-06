package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.blockbench.ModelTextures;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executors;

/** Wires the plain-Java Blockbench model ({@code blockbench/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class BlockbenchConfiguration {

    /** Reads and writes model textures one at a time, off the UI thread, so saves land in order. */
    @Bean
    public ModelTextures.Store blockbenchTextures() {
        return ModelTextures.store(Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("blockbench-textures").daemon(true).factory()));
    }
}
