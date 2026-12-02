package com.laoban.media.infrastructure.storage;

import com.laoban.media.application.port.in.MediaMaintenance;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@Profile("local | test")
@ConditionalOnProperty(name = {"identity.enabled", "media.storage.enabled", "media.cleanup.enabled"}, havingValue = "true")
public class MediaCleanupConfiguration {
    private final MediaMaintenance maintenance;

    public MediaCleanupConfiguration(MediaMaintenance maintenance) {
        this.maintenance = maintenance;
    }

    @Scheduled(fixedDelayString = "${media.cleanup.interval-ms:60000}", initialDelayString = "${media.cleanup.interval-ms:60000}")
    public void sweep() {
        maintenance.sweep();
    }
}
