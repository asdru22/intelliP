package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.settings.SettingsStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the plain-Java settings model ({@code settings/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class SettingsConfiguration {

    @Bean
    public SettingsStore settingsStore(IntelliPProperties properties) {
        return new SettingsStore(properties.ui().resolvedSettingsFile());
    }
}
