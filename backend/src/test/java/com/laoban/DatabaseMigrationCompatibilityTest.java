package com.laoban;

import static org.assertj.core.api.Assertions.assertThat;

import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.application.service.CatalogServiceImpl;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.infrastructure.persistence.JdbcCatalogRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.IntStream;

class DatabaseMigrationCompatibilityTest {
    private static final UUID USER_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID SESSION_ID = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID CURRICULUM_ID =
            UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final UUID LEVEL_ID = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final UUID TOPIC_ID = UUID.fromString("20000000-0000-4000-8000-000000000003");
    private static final UUID WORD_ID = UUID.fromString("20000000-0000-4000-8000-000000000004");
    private static final UUID RELEASE_ID = UUID.fromString("20000000-0000-4000-8000-000000000005");

    @Test
    void
            upgradesExistingV7IdentityAndPublishedCatalogToV22PreservingDataButHidingUnverifiedLegacy() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17-alpine")) {
            postgres.start();
            var dataSource =
                    new DriverManagerDataSource(
                            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            migrate(dataSource, "7");
            seedV7Data(jdbc);

            assertThat(
                            jdbc.queryForObject(
                                    "SELECT hanzi FROM published_catalog_words WHERE word_id=?",
                                    String.class,
                                    WORD_ID))
                    .isEqualTo("学习");

            migrate(dataSource, null);

            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM identity_users WHERE id=?",
                                    Integer.class,
                                    USER_ID))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT role FROM identity_users WHERE id=?",
                                    String.class,
                                    USER_ID))
                    .isEqualTo("ADMIN");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT username FROM identity_users WHERE id=?",
                                    String.class,
                                    USER_ID))
                    .isNull();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM identity_sessions WHERE id=? AND"
                                            + " user_id=? AND revoked_at IS NULL",
                                    Integer.class,
                                    SESSION_ID,
                                    USER_ID))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT schema_label FROM foundation_metadata WHERE id=1",
                                    String.class))
                    .isEqualTo("sprint-0");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT status FROM catalog_releases WHERE id=?",
                                    String.class,
                                    RELEASE_ID))
                    .isEqualTo("PUBLISHED");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT revision_no FROM release_words WHERE release_id=? AND"
                                            + " word_id=?",
                                    Integer.class,
                                    RELEASE_ID,
                                    WORD_ID))
                    .isEqualTo(1);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT code FROM curriculums WHERE id=?",
                                    String.class,
                                    CURRICULUM_ID))
                    .isNull();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM content_audit_logs", Integer.class))
                    .isZero();

            var catalog = new CatalogServiceImpl(new JdbcCatalogRepository(jdbc));
            assertThat(catalog.levels()).isEmpty();
            assertThat(catalog.topics(LEVEL_ID)).isEmpty();
            assertThat(catalog.words(new CatalogSearch("", LEVEL_ID, null, 0, 20)).items())
                    .isEmpty();
            assertThat(catalog.detail(WORD_ID)).isEmpty();
            assertThat(
                            Flyway.configure()
                                    .dataSource(dataSource)
                                    .locations("classpath:db/migration")
                                    .load()
                                    .info()
                                    .current()
                                    .getVersion()
                                    .getVersion())
                    .isEqualTo("31");
        }
    }

    @Test
    void upgradeFromV19PreservesHistoricalCharacterLinksAndSealsOldRevisions() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17-alpine")) {
            postgres.start();
            var dataSource =
                    new DriverManagerDataSource(
                            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            migrate(dataSource, "7");
            seedV7Data(jdbc);
            migrate(dataSource, "19");
            UUID character = UUID.randomUUID();
            jdbc.update("INSERT INTO characters(id,hanzi) VALUES (?,'学')", character);
            jdbc.update(
                    """
INSERT INTO character_revisions(character_id,revision_no,readings,meaning_vi,created_by)
VALUES (?,1,'[{"pinyin":"xué","meaningVi":"Synthetic"}]'::jsonb,'Synthetic',?)
""",
                    character,
                    USER_ID);
            // Legacy link was inserted before V20, including a case-variant reading.
            jdbc.update(
                    """
INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading)
VALUES (?,1,0,?,1,'XUÉ')
""",
                    WORD_ID,
                    character);
            migrate(dataSource, null);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT reading FROM word_character_links WHERE word_id=?",
                                    String.class,
                                    WORD_ID))
                    .isEqualTo("XUÉ");
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            """
INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading)
VALUES (?,1,1,?,1,'xué')
""",
                                            WORD_ID,
                                            character))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class)
                    .hasMessageContaining("sealed");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM word_character_links WHERE word_id=?",
                                    Integer.class,
                                    WORD_ID))
                    .isEqualTo(1);
        }
    }

    @Test
    void r5FreshSchemaIncludesAllVersionedMigrationsWithoutDemo() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17-alpine")) {
            postgres.start();
            var dataSource =
                    new DriverManagerDataSource(
                            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            var flyway =
                    Flyway.configure()
                            .dataSource(dataSource)
                            .locations("classpath:db/migration")
                            .load();
            flyway.migrate();
            assertR5VersionHistory(jdbc);
            assertR5OfflineSchema(jdbc);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog_releases", Long.class))
                    .isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM words", Long.class)).isZero();
            flyway.validate();
            assertThat(flyway.migrate().migrationsExecuted).isZero();
        }
    }

    @Test
    void r5UpgradeV29ToV30PreservesHistoryAndExistingCatalogRows() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17-alpine")) {
            postgres.start();
            var dataSource =
                    new DriverManagerDataSource(
                            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            migrate(dataSource, "7");
            seedV7Data(jdbc);
            migrate(dataSource, "29");
            String historySql =
                    "SELECT version, description, type, script, checksum, success"
                            + " FROM flyway_schema_history WHERE version IS NOT NULL"
                            + " AND version::integer <= 29 ORDER BY version::integer";
            var historyBefore = jdbc.queryForList(historySql);
            assertThat(historyBefore).hasSize(29);
            // Compare database values, not JDBC object identity (e.g. java.sql.Array).
            String wordSql =
                    "SELECT to_jsonb(w)::text FROM word_revisions w WHERE word_id=?"
                            + " ORDER BY revision_no";
            String releaseSql = "SELECT to_jsonb(r)::text FROM catalog_releases r WHERE id=?";
            String linksSql =
                    "SELECT to_jsonb(l)::text FROM release_words l WHERE release_id=?"
                            + " ORDER BY word_id";
            String userSql = "SELECT id,email,role,status FROM identity_users WHERE id=?";
            var wordBefore = jdbc.queryForList(wordSql, String.class, WORD_ID);
            var releaseBefore = jdbc.queryForList(releaseSql, String.class, RELEASE_ID);
            var linksBefore = jdbc.queryForList(linksSql, String.class, RELEASE_ID);
            var userBefore = jdbc.queryForList(userSql, USER_ID);
            assertThat(wordBefore).hasSize(1);
            assertThat(releaseBefore).hasSize(1);
            assertThat(linksBefore).hasSize(1);
            assertThat(userBefore).hasSize(1);
            var flyway =
                    Flyway.configure()
                            .dataSource(dataSource)
                            .locations("classpath:db/migration")
                            .target("30")
                            .load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            assertR5VersionHistory(jdbc, 30);
            assertR5OfflineSchema(jdbc);
            assertThat(jdbc.queryForList(historySql)).isEqualTo(historyBefore);
            assertThat(jdbc.queryForList(wordSql, String.class, WORD_ID)).isEqualTo(wordBefore);
            assertThat(jdbc.queryForList(releaseSql, String.class, RELEASE_ID))
                    .isEqualTo(releaseBefore);
            assertThat(jdbc.queryForList(linksSql, String.class, RELEASE_ID))
                    .isEqualTo(linksBefore);
            assertThat(jdbc.queryForList(userSql, USER_ID)).isEqualTo(userBefore);
            flyway.validate();
            assertThat(flyway.migrate().migrationsExecuted).isZero();
        }
    }

    private static void assertR5VersionHistory(JdbcTemplate jdbc) {
        assertR5VersionHistory(jdbc, 31);
    }

    private static void assertR5VersionHistory(JdbcTemplate jdbc, int expectedMaxVersion) {
        assertThat(
                        jdbc.queryForList(
                                "SELECT version::integer FROM flyway_schema_history"
                                        + " WHERE version IS NOT NULL AND success"
                                        + " ORDER BY version::integer",
                                Integer.class))
                .containsExactlyElementsOf(
                        IntStream.rangeClosed(1, expectedMaxVersion).boxed().toList());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE NOT success",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT checksum FROM flyway_schema_history WHERE version='27'",
                                Integer.class))
                .isEqualTo(27002);
    }

    private static void assertR5OfflineSchema(JdbcTemplate jdbc) {
        assertThat(
                        jdbc.queryForList(
                                "SELECT table_name FROM information_schema.tables"
                                        + " WHERE table_schema='public' AND table_name IN"
                                        + " ('offline_media_decisions','offline_content_packages')"
                                        + " ORDER BY table_name",
                                String.class))
                .containsExactly("offline_content_packages", "offline_media_decisions");
        assertThat(
                        jdbc.queryForList(
                                "SELECT table_name FROM information_schema.views"
                                        + " WHERE table_schema='public' AND table_name IN"
                                        + " ('offline_release_media','offline_release_eligible',"
                                        + "'offline_release_asset_policy') ORDER BY table_name",
                                String.class))
                .containsExactly(
                        "offline_release_asset_policy",
                        "offline_release_eligible",
                        "offline_release_media");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM offline_content_packages", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM offline_media_decisions", Long.class))
                .isZero();
    }

    private static void migrate(DriverManagerDataSource dataSource, String target) {
        var configuration =
                Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
        if (target != null) {
            configuration.target(target);
        }
        configuration.load().migrate();
    }

    private static void seedV7Data(JdbcTemplate jdbc) {
        var now = Timestamp.from(Instant.now());
        jdbc.update(
                """
INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at,username,full_name)
VALUES (?,?,?,?,?,?,NULL,NULL)
""",
                USER_ID,
                "existing@example.test",
                "synthetic-hash",
                "ADMIN",
                "ACTIVE",
                now);
        jdbc.update(
                """
INSERT INTO identity_sessions(id,user_id,created_at,access_expires_at,access_token_id,refresh_expires_at)
VALUES (?,?,?,?,?,?)
""",
                SESSION_ID,
                USER_ID,
                now,
                Timestamp.from(now.toInstant().plusSeconds(3600)),
                UUID.fromString("10000000-0000-4000-8000-000000000003"),
                Timestamp.from(now.toInstant().plusSeconds(7200)));
        jdbc.update(
                "INSERT INTO curriculums(id,name,version) VALUES (?,?,?)",
                CURRICULUM_ID,
                "Existing curriculum",
                "1");
        jdbc.update(
                "INSERT INTO levels(id,curriculum_id,name,description,sort_order) VALUES"
                        + " (?,?,?,?,?)",
                LEVEL_ID,
                CURRICULUM_ID,
                "Published level",
                "Existing description",
                1);
        jdbc.update(
                "INSERT INTO topics(id,level_id,name,sort_order) VALUES (?,?,?,?)",
                TOPIC_ID,
                LEVEL_ID,
                "Existing topic",
                1);
        jdbc.update("INSERT INTO words(id) VALUES (?)", WORD_ID);
        jdbc.update(
                """
INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,meaning_en,search_hanzi,search_pinyin,search_meaning)
VALUES (?,?,?,?,?,?,?,?,?)
""",
                WORD_ID,
                1,
                "学习",
                "xué xí",
                "Học tập",
                "To study",
                "学习",
                "xuexi",
                "hoc tap");
        jdbc.update(
                "INSERT INTO catalog_releases(id,level_id,version,status) VALUES (?,?,?,?)",
                RELEASE_ID,
                LEVEL_ID,
                "release-1",
                "PUBLISHED");
        jdbc.update(
                "INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,?)",
                RELEASE_ID,
                WORD_ID,
                1);
        jdbc.update(
                "INSERT INTO release_word_topics(release_id,level_id,word_id,topic_id) VALUES"
                        + " (?,?,?,?)",
                RELEASE_ID,
                LEVEL_ID,
                WORD_ID,
                TOPIC_ID);
    }
}
