package com.barbersaas.configuration;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Arrays;
import java.util.List;

public final class ExplicitProfileInitializer
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        List<String> profiles = Arrays.asList(applicationContext.getEnvironment().getActiveProfiles());
        boolean local = profiles.contains("local");
        boolean production = profiles.contains("prod");

        if (local == production) {
            throw new IllegalStateException(
                    "Selecione exatamente um perfil de execução: 'local' ou 'prod'.");
        }
    }
}
