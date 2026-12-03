package com.laoban;

import com.laoban.catalog.application.model.CatalogDtos.*;
import com.laoban.catalog.application.service.CatalogServiceImpl;
import com.laoban.catalog.domain.CatalogSearch;
import com.laoban.catalog.infrastructure.persistence.JdbcCatalogRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseMigrationCompatibilityTest {
    private static final UUID USER_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID SESSION_ID = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID CURRICULUM_ID = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final UUID LEVEL_ID = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final UUID TOPIC_ID = UUID.fromString("20000000-0000-4000-8000-000000000003");
    private static final UUID WORD_ID = UUID.fromString("20000000-0000-4000-8000-000000000004");
    private static final UUID RELEASE_ID = UUID.fromString("20000000-0000-4000-8000-000000000005");

    @Test
    void upgradesExistingV7IdentityAndPublishedCatalogToV20WithoutChangingPublicBehavior() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            migrate(dataSource, "7");
            seedV7Data(jdbc);

            var catalog = new CatalogServiceImpl(new JdbcCatalogRepository(jdbc));
            var levelsBefore = catalog.levels();
            var topicsBefore = catalog.topics(LEVEL_ID);
            var wordsBefore = catalog.words(new CatalogSearch("", LEVEL_ID, null, 0, 20));
            var detailBefore = catalog.detail(WORD_ID);
            assertThat(levelsBefore).containsExactly(new Level(LEVEL_ID, "Published level", "Existing description", CURRICULUM_ID, 1, "release-1"));
            assertThat(topicsBefore).hasValueSatisfying(topics ->
                assertThat(topics).containsExactly(new Topic(TOPIC_ID, LEVEL_ID, "Existing topic", 1)));
            assertThat(wordsBefore.items()).containsExactly(new Word(WORD_ID, "学习", "xué xí", "Học tập", LEVEL_ID, "Published level"));
            assertThat(detailBefore).isPresent();

            migrate(dataSource, null);

            assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_users WHERE id=?", Integer.class, USER_ID)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT role FROM identity_users WHERE id=?", String.class, USER_ID)).isEqualTo("ADMIN");
            assertThat(jdbc.queryForObject("SELECT username FROM identity_users WHERE id=?", String.class, USER_ID)).isNull();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM identity_sessions WHERE id=? AND user_id=? AND revoked_at IS NULL", Integer.class, SESSION_ID, USER_ID)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT schema_label FROM foundation_metadata WHERE id=1", String.class)).isEqualTo("sprint-0");
            assertThat(jdbc.queryForObject("SELECT status FROM catalog_releases WHERE id=?", String.class, RELEASE_ID)).isEqualTo("PUBLISHED");
            assertThat(jdbc.queryForObject("SELECT revision_no FROM release_words WHERE release_id=? AND word_id=?", Integer.class, RELEASE_ID, WORD_ID)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT code FROM curriculums WHERE id=?", String.class, CURRICULUM_ID)).isNull();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM content_audit_logs", Integer.class)).isZero();

            assertThat(catalog.levels()).isEqualTo(levelsBefore);
            assertThat(catalog.topics(LEVEL_ID)).isEqualTo(topicsBefore);
            assertThat(catalog.words(new CatalogSearch("", LEVEL_ID, null, 0, 20))).isEqualTo(wordsBefore);
            assertThat(catalog.detail(WORD_ID)).isEqualTo(detailBefore);
            assertThat(Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().info().current().getVersion().getVersion()).isEqualTo("20");
        }
    }

    @Test
    void upgradeFromV19PreservesHistoricalCharacterLinksAndSealsOldRevisions() {
        try (var postgres = new PostgreSQLContainer<>("postgres:17-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            migrate(dataSource, "7");
            seedV7Data(jdbc);
            migrate(dataSource, "19");
            UUID character = UUID.randomUUID();
            jdbc.update("INSERT INTO characters(id,hanzi) VALUES (?,'学')", character);
            jdbc.update("""
                INSERT INTO character_revisions(character_id,revision_no,readings,meaning_vi,created_by)
                VALUES (?,1,'[{"pinyin":"xué","meaningVi":"Synthetic"}]'::jsonb,'Synthetic',?)
                """, character, USER_ID);
            // Legacy link was inserted before V20, including a case-variant reading.
            jdbc.update("""
                INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading)
                VALUES (?,1,0,?,1,'XUÉ')
                """, WORD_ID, character);
            migrate(dataSource, null);
            assertThat(jdbc.queryForObject("SELECT reading FROM word_character_links WHERE word_id=?", String.class, WORD_ID)).isEqualTo("XUÉ");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading)
                VALUES (?,1,1,?,1,'xué')
                """, WORD_ID, character)).isInstanceOf(org.springframework.dao.DataAccessException.class)
                .hasMessageContaining("sealed");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM word_character_links WHERE word_id=?", Integer.class, WORD_ID)).isEqualTo(1);
        }
    }

    private static void migrate(DriverManagerDataSource dataSource, String target) {
        var configuration = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
        if (target != null) {
            configuration.target(target);
        }
        configuration.load().migrate();
    }

    private static void seedV7Data(JdbcTemplate jdbc) {
        var now=Timestamp.from(Instant.now());
        jdbc.update("""
            INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at,username,full_name)
            VALUES (?,?,?,?,?,?,NULL,NULL)
            """, USER_ID, "existing@example.test", "synthetic-hash", "ADMIN", "ACTIVE", now);
        jdbc.update("""
            INSERT INTO identity_sessions(id,user_id,created_at,access_expires_at,access_token_id,refresh_expires_at)
            VALUES (?,?,?,?,?,?)
            """, SESSION_ID, USER_ID, now, Timestamp.from(now.toInstant().plusSeconds(3600)),
            UUID.fromString("10000000-0000-4000-8000-000000000003"), Timestamp.from(now.toInstant().plusSeconds(7200)));
        jdbc.update("INSERT INTO curriculums(id,name,version) VALUES (?,?,?)", CURRICULUM_ID, "Existing curriculum", "1");
        jdbc.update("INSERT INTO levels(id,curriculum_id,name,description,sort_order) VALUES (?,?,?,?,?)", LEVEL_ID, CURRICULUM_ID, "Published level", "Existing description", 1);
        jdbc.update("INSERT INTO topics(id,level_id,name,sort_order) VALUES (?,?,?,?)", TOPIC_ID, LEVEL_ID, "Existing topic", 1);
        jdbc.update("INSERT INTO words(id) VALUES (?)", WORD_ID);
        jdbc.update("""
            INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,meaning_en,search_hanzi,search_pinyin,search_meaning)
            VALUES (?,?,?,?,?,?,?,?,?)
            """, WORD_ID, 1, "学习", "xué xí", "Học tập", "To study", "学习", "xuexi", "hoc tap");
        jdbc.update("INSERT INTO catalog_releases(id,level_id,version,status) VALUES (?,?,?,?)", RELEASE_ID, LEVEL_ID, "release-1", "PUBLISHED");
        jdbc.update("INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,?)", RELEASE_ID, WORD_ID, 1);
        jdbc.update("INSERT INTO release_word_topics(release_id,level_id,word_id,topic_id) VALUES (?,?,?,?)", RELEASE_ID, LEVEL_ID, WORD_ID, TOPIC_ID);
    }
}
