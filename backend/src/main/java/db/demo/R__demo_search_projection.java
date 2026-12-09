package db.demo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.catalog.infrastructure.persistence.JdbcReleaseSearchProjection;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.util.UUID;

public class R__demo_search_projection extends BaseJavaMigration {
    @Override
    public Integer getChecksum() {
        return 20002;
    }

    @Override
    public void migrate(Context context) {
        var jdbc = new JdbcTemplate(new SingleConnectionDataSource(context.getConnection(), true));
        new JdbcReleaseSearchProjection(jdbc, new ObjectMapper())
                .buildProjection(UUID.fromString("00000000-0000-4000-8000-000000000050"));
    }
}
