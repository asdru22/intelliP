package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.misode.MisodeCatalog;
import com.asdrucorp.intellip.misode.MisodeGeneratorSource;
import com.asdrucorp.intellip.misode.PackMirror;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.Executors;

/** Wires the plain-Java misode model ({@code misode/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class MisodeConfiguration {

    @Bean
    public MisodeGeneratorSource misodeGenerators(IntelliPProperties properties) {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "misode", "config.json");
        return MisodeCatalog.overHttp(URI.create(properties.misode().configUrl()), cache);
    }

    /** Plans the project mirror one at a time, off the UI thread. */
    @Bean
    public PackMirror.Planner misodeMirror() {
        return PackMirror.planner(Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("misode-mirror").daemon(true).factory()));
    }
}
