package ru.mirea.dissertation.bootstrap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "ru.mirea.dissertation")
public class DissertationConclusionsApplication {
    public static void main(String[] args) {
        SpringApplication.run(DissertationConclusionsApplication.class, args);
    }
}
