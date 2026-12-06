package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.sound.SoundOutput;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the plain-Java sound model ({@code sound/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class SoundConfiguration {

    /** Sounds play through Java Sound. */
    @Bean
    public SoundOutput soundOutput() {
        return new JavaSoundOutput();
    }
}
