package com.laoban.media.infrastructure.storage;

import com.laoban.media.application.port.out.MediaStorage;
import com.laoban.media.application.port.out.MediaStaging;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.nio.file.Path;

@Configuration
@Profile("local | test")
@ConditionalOnProperty(name = "media.storage.enabled", havingValue = "true")
public class MediaStorageConfiguration {

    @Bean
    MediaStaging mediaStaging(@Value("${media.storage.root:private-data/media}") String root) {
        return new LocalMediaStaging(Path.of(root));
    }

    @Bean
    MediaStorage mediaStorage(
            @Value("${media.storage.root:private-data/media}") String root
    ) {
        return new LocalMediaStorage(Path.of(root));
    }
}
