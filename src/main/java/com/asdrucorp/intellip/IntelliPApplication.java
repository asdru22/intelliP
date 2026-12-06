package com.asdrucorp.intellip;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Entry point. Spring provides DI, configuration and events; the UI is plain Swing on the EDT. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class IntelliPApplication {

    static void main(String[] args) {
        new SpringApplicationBuilder(IntelliPApplication.class)
                .headless(false)
                .web(WebApplicationType.NONE)
                .run(args);
    }
}
