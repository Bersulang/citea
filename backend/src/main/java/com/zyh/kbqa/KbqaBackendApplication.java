package com.zyh.kbqa;

import com.zyh.kbqa.config.EnvCheck;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;

@EnableAsync
@ConfigurationPropertiesScan
@SpringBootApplication
public class KbqaBackendApplication {

    public static void main(String[] args) {
        EnvCheck.verifyOrExit();
        SpringApplication.run(KbqaBackendApplication.class, args);
    }
}
