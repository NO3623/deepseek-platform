package com.dsh.platform.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModelCatalogTest {

    @Test
    void defaultsToOpenCodeGoDeepSeekModel() {
        assertEquals("deepseek-v4.1-flash", ModelCatalog.resolve(null));
        assertEquals("deepseek-v4.1-flash", ModelCatalog.resolve(" "));
    }

    @Test
    void mapsLegacyAndPrefixedIds() {
        assertEquals("deepseek-v4.1-flash", ModelCatalog.resolve("deepseek-flash"));
        assertEquals("deepseek-v4.1-flash", ModelCatalog.resolve("deepseek-v4.1-flash-1017"));
        assertEquals("deepseek-v4.1-flash", ModelCatalog.resolve("opencode-go/deepseek-v4.1-flash"));
        assertEquals("kimi-k3.1-pro", ModelCatalog.resolve("kimi-k3.1-pro"));
    }

    @Test
    void exposesCatalogEntries() {
        assertTrue(ModelCatalog.models().stream()
                .anyMatch(model -> "deepseek-v4.1-flash".equals(model.get("id"))));
    }
}
