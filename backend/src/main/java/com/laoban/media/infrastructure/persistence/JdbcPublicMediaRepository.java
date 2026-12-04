package com.laoban.media.infrastructure.persistence;

import com.laoban.media.application.port.out.PublicMediaRepository;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcPublicMediaRepository implements PublicMediaRepository {
    private final JdbcTemplate jdbc;

    public JdbcPublicMediaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ObjectRef> eligible(UUID assetId) {
        return jdbc
                .query(
                        """
SELECT o.format,o.sha256,o.size_bytes FROM media_assets a JOIN media_objects o ON o.id=a.object_id
WHERE a.id=? AND a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'
AND EXISTS(SELECT 1 FROM visible_catalog_media m WHERE m.asset_id=a.id)
""",
                        (r, i) ->
                                new ObjectRef(
                                        new StorageKey(
                                                MediaFormat.valueOf(r.getString("format")),
                                                r.getString("sha256")),
                                        r.getLong("size_bytes")),
                        assetId)
                .stream()
                .findFirst();
    }
}
