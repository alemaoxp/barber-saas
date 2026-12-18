package com.barbersaas.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProductionCorsOriginValidatorTest {

    @Test
    void acceptsOneOrMoreExactHttpsOrigins() {
        assertEquals(List.of("https://jhow.example", "https://www.jhow.example"),
                ProductionCorsOriginValidator.validate(
                        "https://jhow.example, https://www.jhow.example"));
    }

    @Test
    void rejectsWildcardsHttpOriginsPathsAndEmptyEntries() {
        assertThrows(IllegalArgumentException.class,
                () -> ProductionCorsOriginValidator.validate("https://*.pages.dev"));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionCorsOriginValidator.validate("http://jhow.example"));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionCorsOriginValidator.validate("https://jhow.example/app"));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionCorsOriginValidator.validate("https://jhow.example,"));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionCorsOriginValidator.validate(" "));
    }
}
