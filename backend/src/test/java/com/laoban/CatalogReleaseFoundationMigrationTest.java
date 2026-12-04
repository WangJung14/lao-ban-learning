package com.laoban;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.content.infrastructure.persistence.JdbcLevelRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

class CatalogReleaseFoundationMigrationTest {
    @Test
    void upgradesV20PreservesHistoricalImportAndAllowsOnlyOneOpenDraft() {
        try (var db = new PostgreSQLContainer<>("postgres:17-alpine")) {
            db.start();
            var source =
                    new DriverManagerDataSource(
                            db.getJdbcUrl(), db.getUsername(), db.getPassword());
            var jdbc = new JdbcTemplate(source);
            Flyway.configure()
                    .dataSource(source)
                    .locations("classpath:db/migration")
                    .target("20")
                    .load()
                    .migrate();
            UUID actor = UUID.randomUUID(),
                    curriculum = UUID.randomUUID(),
                    level = UUID.randomUUID();
            UUID historic = UUID.randomUUID(), job = UUID.randomUUID(), word = UUID.randomUUID();
            jdbc.update(
                    "INSERT INTO"
                        + " identity_users(id,email,password_hash,role,status,email_verified_at)"
                        + " VALUES (?,?,'fixture','ADMIN','ACTIVE',now())",
                    actor,
                    actor + "@example.test");
            jdbc.update(
                    "INSERT INTO curriculums(id,name,version) VALUES (?,'Fixture','1')",
                    curriculum);
            jdbc.update(
                    "INSERT INTO levels(id,curriculum_id,name,description,sort_order) VALUES"
                            + " (?,?,'Fixture','',0)",
                    level,
                    curriculum);
            jdbc.update(
                    "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                            + " (?,?,'old','RETIRED')",
                    historic,
                    level);
            jdbc.update(
                    "INSERT INTO"
                        + " content_level_drafts(release_id,level_id,name,description,sort_order)"
                        + " VALUES (?,?,'Historic','',0)",
                    historic,
                    level);
            jdbc.update(
                    """
INSERT INTO content_import_jobs(id,actor_id,idempotency_key,payload_hash,draft_id,
    schema_version,mode,source_name,license_reference,status,total_items)
VALUES (?,?,?,?,?,'1','CREATE_ONLY','fixture','fixture','CANCELLED',1)
""",
                    job,
                    actor,
                    UUID.randomUUID(),
                    "a".repeat(64),
                    historic);
            jdbc.update("INSERT INTO words(id) VALUES (?)", word);
            jdbc.update(
                    """
INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning)
VALUES (?,1,'学','xué','Học','学','xue','hoc')
""",
                    word);
            jdbc.update(
                    "INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,1)",
                    historic,
                    word);
            var flyway =
                    Flyway.configure()
                            .dataSource(source)
                            .locations("classpath:db/migration")
                            .load();
            flyway.migrate();
            flyway.validate();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT closed_at IS NOT NULL FROM content_level_drafts WHERE"
                                            + " release_id=?",
                                    Boolean.class,
                                    historic))
                    .isTrue();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT draft_id FROM content_import_jobs WHERE id=?",
                                    UUID.class,
                                    job))
                    .isEqualTo(historic);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT revision_no FROM release_words WHERE release_id=? AND"
                                            + " word_id=?",
                                    Integer.class,
                                    historic,
                                    word))
                    .isEqualTo(1);
            var levels = new JdbcLevelRepository(jdbc);
            assertThat(levels.findLevel(level).orElseThrow().draftId()).isNull();
            rejects(
                    () ->
                            jdbc.update(
                                    "UPDATE content_level_drafts SET name='changed' WHERE"
                                            + " release_id=?",
                                    historic));
            rejects(() -> jdbc.update("DELETE FROM release_words WHERE release_id=?", historic));
            UUID open = UUID.randomUUID();
            jdbc.update(
                    "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                            + " (?,?,'new','DRAFT')",
                    open,
                    level);
            jdbc.update(
                    "INSERT INTO"
                        + " content_level_drafts(release_id,level_id,name,description,sort_order)"
                        + " VALUES (?,?,'New','',0)",
                    open,
                    level);
            assertThat(levels.findLevel(level).orElseThrow().draftId()).isEqualTo(open);
            assertThat(levels.find(historic, false)).isEmpty();
            assertThat(levels.find(open, false)).isPresent();
            rejects(
                    () ->
                            jdbc.update(
                                    "UPDATE content_level_drafts SET closed_at=now() WHERE"
                                            + " release_id=?",
                                    open));
            assertThat(levels.find(open, false)).isPresent();
            UUID duplicate = UUID.randomUUID();
            jdbc.update(
                    "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                            + " (?,?,'other','DRAFT')",
                    duplicate,
                    level);
            rejects(() -> jdbc.update("DELETE FROM catalog_releases WHERE id=?", duplicate));
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM catalog_releases WHERE id=?",
                                    Integer.class,
                                    duplicate))
                    .isEqualTo(1);
            rejects(
                    () ->
                            jdbc.update(
                                    "INSERT INTO"
                                        + " content_level_drafts(release_id,level_id,name,description,sort_order)"
                                        + " VALUES (?,?,'Other','',0)",
                                    duplicate,
                                    level));
            rejects(
                    () ->
                            jdbc.update(
                                    "UPDATE catalog_releases SET status='PUBLISHED' WHERE id=?",
                                    open));
            jdbc.update(
                    "INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,1)",
                    open,
                    word);
            jdbc.update(
                    "INSERT INTO"
                        + " published_level_snapshots(release_id,level_id,curriculum_id,name,description,sort_order)"
                        + " VALUES (?,?,?,'New','',0)",
                    open,
                    level,
                    curriculum);
            rejects(() -> seal(jdbc, open, actor, 2));
            seal(jdbc, open, actor, 1);
            assertThat(
                            jdbc.update(
                                    "UPDATE content_level_drafts SET closed_at=now() WHERE"
                                            + " release_id=?",
                                    open))
                    .isEqualTo(1);
            assertThat(levels.find(open, false)).isEmpty();
            rejects(() -> jdbc.update("DELETE FROM release_words WHERE release_id=?", open));
            rejects(
                    () ->
                            jdbc.update(
                                    "UPDATE published_level_snapshots SET name='changed' WHERE"
                                            + " release_id=?",
                                    open));
            rejects(
                    () ->
                            jdbc.update(
                                    "DELETE FROM catalog_release_seals WHERE release_id=?", open));
            UUID decision = UUID.randomUUID();
            jdbc.update(
                    """
INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,evidence_reference,reason,actor_id)
VALUES (?,?,?,'CLEARED','synthetic fixture','test',?)
""",
                    decision,
                    open,
                    "b".repeat(64),
                    actor);
            rejects(
                    () ->
                            jdbc.update(
                                    "UPDATE release_distribution_decisions SET status='RESTRICTED'"
                                            + " WHERE id=?",
                                    decision));
        }
    }

    private static void seal(JdbcTemplate jdbc, UUID release, UUID actor, long count) {
        jdbc.update(
                """
INSERT INTO catalog_release_seals(release_id,schema_version,content_digest,policy_version,kind,sealed_by,word_count,character_count,link_count)
VALUES (?,1,?,1,'MANAGED',?,?,0,0)
""",
                release,
                "b".repeat(64),
                actor,
                count);
    }

    private static void rejects(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOf(DataAccessException.class);
    }
}
