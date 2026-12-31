package com.codersanket.agroassist;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AgroassistApplication {

    public static void main(String[] args) {
        var application = new SpringApplication(AgroassistApplication.class);
        application.setDefaultProperties(localSettings(Path.of("")));
        application.run(args);
    }

    // Only the application launcher reads local secrets. Test contexts keep their own configuration.
    static Map<String, Object> localSettings(Path directory) {
        Path root = Files.isRegularFile(directory.resolve("pom.xml")) ? directory.resolve("..") : directory;
        return Map.of("spring.config.additional-location",
                "optional:" + root.resolve(".env").normalize().toUri() + "[.properties]");
    }
}
