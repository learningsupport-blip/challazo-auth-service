package com.challazo.auth.settings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * On startup, stores the default Profile Password (12345678) when there is none, as
 * challazo-backend's seeder does. verify and change also do it if the row goes missing.
 */
@Component
public class ProfilePasswordSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProfilePasswordSeeder.class);

    private final ProfilePasswordService profilePassword;

    public ProfilePasswordSeeder(ProfilePasswordService profilePassword) {
        this.profilePassword = profilePassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (profilePassword.ensureDefault()) {
            log.info("Stored the default Profile Password");
        }
    }
}
