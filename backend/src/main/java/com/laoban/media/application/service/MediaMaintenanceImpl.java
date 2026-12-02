package com.laoban.media.application.service;

import com.laoban.media.application.port.in.MediaMaintenance;
import com.laoban.media.application.port.out.MediaRepository;
import com.laoban.media.application.port.out.MediaStaging;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.util.UUID;

@Service
@Profile("local | test")
@ConditionalOnProperty(name = {"identity.enabled", "media.storage.enabled", "media.cleanup.enabled"}, havingValue = "true")
public class MediaMaintenanceImpl implements MediaMaintenance {
    private static final UUID START = new UUID(0, 0);
    private static final int BATCH = 100;
    private final MediaRepository repository;
    private final MediaStaging staging;
    private final TransactionTemplate transactions;
    private UUID cursor = START;

    public MediaMaintenanceImpl(MediaRepository repository, MediaStaging staging, PlatformTransactionManager manager) {
        this.repository = repository;
        this.staging = staging;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setTimeout(15);
    }

    @Override
    public synchronized void sweep() {
        var candidates = repository.cleanupCandidates(cursor, BATCH);
        for (UUID id : candidates) {
            cursor = id;
            try {
                var row = transactions.execute(status -> {
                    var upload = repository.upload(id, true).orElse(null);
                    if (upload == null) {
                        return null;
                    }
                    if (!upload.status().terminal()) {
                        if (!repository.expire(id)) {
                            return null;
                        }
                        upload = repository.upload(id, false).orElseThrow();
                    }
                    return upload;
                });
                // Terminal status is immutable. Delete only its private staging after commit.
                if (row != null) {
                    staging.discard(id, row.object());
                    LoggerFactory.getLogger(MediaMaintenanceImpl.class).debug("Terminal upload staging checked: {} ({})", id, row.status());
                }
            } catch (IOException | RuntimeException failure) {
                LoggerFactory.getLogger(MediaMaintenanceImpl.class).warn("Staging cleanup pending for {}", id);
            }
        }
        if (candidates.size() < BATCH) {
            cursor = START;
        }
    }
}
