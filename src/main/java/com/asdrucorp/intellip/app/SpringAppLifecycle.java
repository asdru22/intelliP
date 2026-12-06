package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.presenter.AppLifecycle;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/** Shuts down the Spring context and the JVM, off the EDT so windows can close cleanly. */
@Component
public class SpringAppLifecycle implements AppLifecycle {

    private final ConfigurableApplicationContext context;

    public SpringAppLifecycle(ConfigurableApplicationContext context) {
        this.context = context;
    }

    @Override
    public void exit() {
        Thread.ofPlatform().name("shutdown").start(() -> System.exit(SpringApplication.exit(context)));
    }
}
