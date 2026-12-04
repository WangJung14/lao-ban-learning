package db.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.infrastructure.persistence.JdbcReleaseSearchProjection;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.util.UUID;

public class V27__backfill_dictionary_search_projection extends BaseJavaMigration {
    @Override
    public Integer getChecksum() {
        return 27002;
    }

    @Override
    public void migrate(Context context) {
        var jdbc = new JdbcTemplate(new SingleConnectionDataSource(context.getConnection(), true));
        var projection = new JdbcReleaseSearchProjection(jdbc, new ObjectMapper());
        var releases =
                jdbc.query(
                        """
SELECT release_id FROM catalog_release_seals WHERE kind='MANAGED'
UNION
SELECT id FROM catalog_releases WHERE id='00000000-0000-4000-8000-000000000050'::uuid
AND version='demo-1' AND status='PUBLISHED'
ORDER BY 1
""",
                        (row, i) -> row.getObject(1, UUID.class));
        releases.forEach(projection::buildProjection);
    }
}
