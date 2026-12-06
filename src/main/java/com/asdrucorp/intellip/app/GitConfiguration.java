package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.git.CliGit;
import com.asdrucorp.intellip.git.GitClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the plain-Java Git model ({@code git/}) into Spring: the {@code git} executable on the PATH. */
@Configuration(proxyBeanMethods = false)
public class GitConfiguration {

    @Bean
    public GitClient gitClient() {
        return new CliGit();
    }
}
