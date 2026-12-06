package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/** Wires the plain-Java pixel editor model ({@code pixelart/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class PixelArtConfiguration {

    /** PNG files through ImageIO; sidecars of files outside a project go to {@code ~/.intellip/pixelart}. */
    @Bean
    public PixelArtFiles pixelArtFiles() {
        return new PixelArtFiles(new ImageIoPngCodec(),
                Path.of(System.getProperty("user.home"), ".intellip", "pixelart"));
    }
}
