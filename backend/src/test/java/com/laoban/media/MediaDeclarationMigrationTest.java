package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

class MediaDeclarationMigrationTest {

    @Test
    void upgradesV17WithoutInventingLegacyMetadataAndGuardsNewDeclarations() {
        try (var db = new PostgreSQLContainer<>("postgres:17-alpine")) {
            db.start();
            var source =
                    new DriverManagerDataSource(
                            db.getJdbcUrl(), db.getUsername(), db.getPassword());
            var jdbc = new JdbcTemplate(source);
            Flyway.configure()
                    .dataSource(source)
                    .locations("classpath:db/migration")
                    .target("17")
                    .load()
                    .migrate();
            UUID admin = UUID.randomUUID();
            jdbc.update(
                    """
                    INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at)
                    VALUES (?,?,'synthetic','ADMIN','ACTIVE',now())
                    """,
                    admin,
                    admin + "@example.test");
            UUID legacy = UUID.randomUUID();
            String hash = "a".repeat(64);
            jdbc.update(
                    """
INSERT INTO media_uploads(id,created_by,idempotency_key,declared_format,declared_sha256,declared_size_bytes,expires_at)
VALUES (?,?,?,'MP3',?,100,now()+interval '1 hour')
""",
                    legacy,
                    admin,
                    UUID.randomUUID(),
                    hash);
            UUID object = UUID.randomUUID();
            jdbc.update(
                    "INSERT INTO media_objects(id,format,sha256,size_bytes) VALUES (?,'MP3',?,100)",
                    object,
                    hash);
            UUID asset = UUID.randomUUID();
            jdbc.update(
                    """
INSERT INTO media_assets(id,object_id,media_type,source_type,provider,source_reference,license_reference,created_by)
VALUES (?,?,'AUDIO','NATIVE','fixture','original','internal',?)
""",
                    asset,
                    object,
                    admin);
            var latest =
                    Flyway.configure()
                            .dataSource(source)
                            .locations("classpath:db/migration")
                            .load();
            latest.migrate();
            latest.validate();
            assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("27");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT declaration IS NULL FROM media_uploads WHERE id=?",
                                    Boolean.class,
                                    legacy))
                    .isTrue();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT row_version FROM media_assets WHERE id=?",
                                    Long.class,
                                    asset))
                    .isEqualTo(1L);
            rejects(
                    () ->
                            jdbc.update(
                                    "UPDATE media_uploads SET status='UPLOADED',uploaded_at=now()"
                                            + " WHERE id=?",
                                    legacy));
            jdbc.update(
                    "UPDATE media_uploads SET"
                            + " status='FAILED',terminal_at=now(),failure_code='LEGACY_DECLARATION'"
                            + " WHERE id=?",
                    legacy);
            rejects(() -> insert(jdbc, admin, UUID.randomUUID(), hash, null));
            rejects(() -> insert(jdbc, admin, UUID.randomUUID(), hash, "{}"));
            UUID upload = UUID.randomUUID();
            String declaration =
                    """
{"sourceType":"NATIVE","provider":"fixture","sourceReference":"original","licenseReference":"internal","provenance":{}}
""";
            insert(jdbc, admin, upload, hash, declaration);
            rejects(
                    () ->
                            jdbc.update(
                                    "UPDATE media_uploads SET declaration='{}'::jsonb WHERE id=?",
                                    upload));
            jdbc.update(
                    "UPDATE media_uploads SET status='UPLOADED',uploaded_at=now() WHERE id=?",
                    upload);
            UUID wrong = UUID.randomUUID();
            jdbc.update(
                    """
INSERT INTO media_assets(id,object_id,media_type,source_type,provider,source_reference,license_reference,created_by)
VALUES (?,?,'AUDIO','NATIVE','fixture','different','internal',?)
""",
                    wrong,
                    object,
                    admin);
            rejects(() -> complete(jdbc, upload, wrong));
            complete(jdbc, upload, asset);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT asset_id FROM media_uploads WHERE id=?",
                                    UUID.class,
                                    upload))
                    .isEqualTo(asset);
            jdbc.update(
                    """
UPDATE media_assets SET review_status='APPROVED',reviewed_by=?,reviewed_at=now(),review_reason='fixture'
WHERE id=?
""",
                    admin,
                    asset);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT row_version FROM media_assets WHERE id=?",
                                    Long.class,
                                    asset))
                    .isEqualTo(2L);
            rejects(() -> jdbc.update("UPDATE media_assets SET row_version=99 WHERE id=?", asset));
        }
    }

    private static void insert(
            JdbcTemplate jdbc, UUID admin, UUID upload, String hash, String declaration) {
        jdbc.update(
                """
INSERT INTO media_uploads(id,created_by,idempotency_key,declared_format,declared_sha256,
    declared_size_bytes,expires_at,declaration)
VALUES (?,?,?,'MP3',?,100,now()+interval '1 hour',CAST(? AS jsonb))
""",
                upload,
                admin,
                UUID.randomUUID(),
                hash,
                declaration);
    }

    private static void complete(JdbcTemplate jdbc, UUID upload, UUID asset) {
        jdbc.update(
                "UPDATE media_uploads SET status='COMPLETED',terminal_at=now(),asset_id=? WHERE"
                        + " id=?",
                asset,
                upload);
    }

    private static void rejects(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOf(DataAccessException.class);
    }
}
