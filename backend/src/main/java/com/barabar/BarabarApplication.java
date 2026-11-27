package com.barabar;

import com.barabar.config.ProdSettingsCheck;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class BarabarApplication {

    public static void main(String[] args) {
        application().run(args);
    }

    /** The application as it is really started, production settings check included. */
    public static SpringApplicationBuilder application() {
        ApplicationListener<ApplicationEnvironmentPreparedEvent> settingsCheck =
                event -> ProdSettingsCheck.check(event.getEnvironment());
        return new SpringApplicationBuilder(BarabarApplication.class).listeners(settingsCheck);
    }
}
