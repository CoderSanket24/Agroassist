package com.codersanket.agroassist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;

class LocalSettingsTest {
    @Test
    void launcherLoadsOptionalRootSettingsFromEitherWorkingDirectory(@TempDir Path root) throws IOException {
        Path backend = Files.createDirectory(root.resolve("agroassist"));
        Files.createFile(backend.resolve("pom.xml"));
        var defaults = AgroassistApplication.localSettings(root);
        assertEquals(defaults, AgroassistApplication.localSettings(backend));
        Files.writeString(root.resolve(".env"), "LOCAL_TEST_KEY=from-file\n");
        var application = new SpringApplication(LocalSettingsTest.class);
        application.setDefaultProperties(defaults);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (var context = application.run("--spring.main.banner-mode=off", "--spring.main.log-startup-info=false")) {
            assertEquals("from-file", context.getEnvironment().getProperty("LOCAL_TEST_KEY"));
        }
    }
}
