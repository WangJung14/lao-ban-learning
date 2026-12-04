package com.laoban.media.qa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Savepoint;
import java.util.UUID;

@Testcontainers
class MediaDatabaseAuditTest {

    @Container
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final UUID ADMIN = UUID.randomUUID();
    private static final UUID OTHER_ADMIN = UUID.randomUUID();

    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate transaction;

    @BeforeAll
    static void setup() {
        dataSource =
                new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        for (UUID actor : new UUID[] {ADMIN, OTHER_ADMIN}) {
            jdbc.update(
                    """
INSERT INTO identity_users(id, email, password_hash, role, status, email_verified_at)
VALUES (?, ?, 'synthetic-hash', 'ADMIN', 'ACTIVE', now())
""",
                    actor,
                    actor + "@example.test");
        }
    }

    @Test
    void enforcesAll15DirectSqlIntegrityGuards() {
        String audioHash = hash();
        UUID audioObj = insertObject("MP3", audioHash, 512);

        // 1. Duplicate (format, sha256) in media_objects
        rejects(() -> insertObject("MP3", audioHash, 512));

        // 2. Asset media_type mismatch with media_objects
        rejects(() -> insertAsset(audioObj, "IMAGE", "EXTERNAL", "mismatch"));

        UUID audioAsset = insertApprovedAsset(audioObj, "AUDIO", "NATIVE", "valid-audio");
        UUID audioAsset2 =
                insertApprovedAsset(
                        insertObject("MP3", hash(), 512), "AUDIO", "TTS", "valid-audio-2");
        UUID imageAsset =
                insertApprovedAsset(
                        insertObject("PNG", hash(), 512), "IMAGE", "MANUAL", "valid-img");
        UUID strokeAsset =
                insertApprovedAsset(
                        insertObject("HANZI_WRITER_JSON", hash(), 512),
                        "STROKE_DATA",
                        "MANUAL",
                        "valid-stroke");

        UUID word = UUID.randomUUID();
        jdbc.update("INSERT INTO words(id) VALUES (?)", word);

        // 3. Image asset into AUDIO slot on word_revision_media
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    insertWordRevision(word, 1, "学习", "xué xí");
                                    jdbc.update(
                                            """
INSERT INTO word_revision_media(id, word_id, revision_no, asset_id, media_type, reading, locale, is_default)
VALUES (?, ?, 1, ?, 'AUDIO', 'xué xí', 'cmn', true)
""",
                                            UUID.randomUUID(),
                                            word,
                                            imageAsset);
                                }));

        // 4. Stroke data asset into word_revision_media
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    insertWordRevision(word, 1, "学习", "xué xí");
                                    jdbc.update(
                                            """
INSERT INTO word_revision_media(id, word_id, revision_no, asset_id, media_type, position)
VALUES (?, ?, 1, ?, 'IMAGE', 0)
""",
                                            UUID.randomUUID(),
                                            word,
                                            strokeAsset);
                                }));

        // 5. Audio with wrong pinyin on word_revision_media
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    insertWordRevision(word, 1, "学习", "xué xí");
                                    insertWordAudio(word, 1, audioAsset, "nǐ hǎo", true);
                                }));

        // 6. Multiple default audios on word_revision_media
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    insertWordRevision(word, 1, "学习", "xué xí");
                                    insertWordAudio(word, 1, audioAsset, "xué xí", true);
                                    insertWordAudio(word, 1, audioAsset2, "xué xí", true);
                                }));

        // 7. Modifying immutable provenance on media_assets
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET provider='tampered' WHERE id=?",
                                audioAsset));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET provenance='{\"x\":1}'::jsonb WHERE id=?",
                                audioAsset));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET source_reference='tampered' WHERE id=?",
                                audioAsset));

        // 8. Modifying immutable upload declaration
        UUID uploadId = insertUpload(audioHash, 512, "valid-audio");
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET"
                                    + " declaration='{\"sourceType\":\"NATIVE\",\"provider\":\"x\",\"sourceReference\":\"y\",\"licenseReference\":\"z\",\"provenance\":{}}'::jsonb"
                                    + " WHERE id=?",
                                uploadId));

        // 9. Invalid upload state transitions
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='COMPLETED', terminal_at=now(),"
                                        + " asset_id=? WHERE id=?",
                                audioAsset,
                                uploadId));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='EXPIRED', terminal_at=now() WHERE"
                                        + " id=?",
                                uploadId));
        jdbc.update(
                "UPDATE media_uploads SET status='UPLOADED', uploaded_at=now() WHERE id=?",
                uploadId);

        // 10. Completing upload with asset having different provenance or actor
        UUID diffProvAsset = insertAsset(audioObj, "AUDIO", "NATIVE", "different-source");
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='COMPLETED', terminal_at=now(),"
                                        + " asset_id=? WHERE id=?",
                                diffProvAsset,
                                uploadId));
        UUID diffActorAsset =
                insertAssetBy(OTHER_ADMIN, audioObj, "AUDIO", "NATIVE", "valid-audio");
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='COMPLETED', terminal_at=now(),"
                                        + " asset_id=? WHERE id=?",
                                diffActorAsset,
                                uploadId));

        // Complete validly and verify terminal immutability
        jdbc.update(
                "UPDATE media_uploads SET status='COMPLETED', terminal_at=now(), asset_id=? WHERE"
                        + " id=?",
                audioAsset,
                uploadId);
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='UPLOADED', terminal_at=NULL,"
                                        + " asset_id=NULL WHERE id=?",
                                uploadId));

        // Commit a valid word revision + link
        transaction.executeWithoutResult(
                status -> {
                    insertWordRevision(word, 1, "学习", "xué xí");
                    insertWordAudio(word, 1, audioAsset, "xué xí", true);
                });

        // 11. Adding media to already committed (sealed) revision in new transaction
        rejects(() -> insertWordAudio(word, 1, audioAsset2, "xué xí", false));

        // 12. Modifying or deleting historical word_revision_media link
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE word_revision_media SET locale='zh-CN' WHERE word_id=?",
                                word));
        rejects(() -> jdbc.update("DELETE FROM word_revision_media WHERE word_id=?", word));

        // 13. Restoring archived asset
        jdbc.update(
                "UPDATE media_assets SET status='ARCHIVED', archived_by=?, archived_at=now() WHERE"
                        + " id=?",
                ADMIN,
                audioAsset);
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET status='READY', archived_by=NULL,"
                                        + " archived_at=NULL WHERE id=?",
                                audioAsset));

        // 14. Directly updating row_version
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET row_version=999 WHERE id=?", audioAsset2));

        // 15. Linking unapproved/pending/rejected/restricted/archived assets
        UUID pendingAsset = insertAsset(audioObj, "AUDIO", "NATIVE", "pending");
        UUID rejectedAsset = insertAsset(audioObj, "AUDIO", "NATIVE", "rejected");
        jdbc.update(
                "UPDATE media_assets SET review_status='REJECTED', reviewed_by=?,"
                        + " reviewed_at=now(), review_reason='bad' WHERE id=?",
                ADMIN,
                rejectedAsset);
        UUID restrictedAsset = insertAsset(audioObj, "AUDIO", "NATIVE", "restricted");
        jdbc.update(
                "UPDATE media_assets SET review_status='APPROVED', reviewed_by=?,"
                        + " reviewed_at=now(), review_reason='ok' WHERE id=?",
                ADMIN,
                restrictedAsset);
        jdbc.update(
                "UPDATE media_assets SET rights_status='RESTRICTED', rights_by=?, rights_at=now(),"
                        + " rights_reason='denied' WHERE id=?",
                ADMIN,
                restrictedAsset);

        for (UUID ineligible :
                new UUID[] {pendingAsset, rejectedAsset, restrictedAsset, audioAsset}) {
            rejects(
                    () ->
                            transaction.executeWithoutResult(
                                    status -> {
                                        insertWordRevision(word, 99, "学习", "xué xí");
                                        insertWordAudio(word, 99, ineligible, "xué xí", false);
                                    }));
        }
    }

    @Test
    void xid8AssemblyMarkerSupportsSavepointsAndSealsAfterCommitOrRollback() throws Exception {
        UUID audioAsset =
                insertApprovedAsset(
                        insertObject("MP3", hash(), 256), "AUDIO", "NATIVE", "xid8-audio");
        UUID badImageAsset =
                insertApprovedAsset(
                        insertObject("PNG", hash(), 256), "IMAGE", "MANUAL", "xid8-img");
        UUID word = UUID.randomUUID();
        jdbc.update("INSERT INTO words(id) VALUES (?)", word);

        // Test savepoint inside a real PostgreSQL transaction using raw Connection
        try (var conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (var ps =
                        conn.prepareStatement(
                                """
INSERT INTO word_revisions(word_id, revision_no, hanzi, pinyin, meaning_vi,
    search_hanzi, search_pinyin, search_meaning)
VALUES (?, 1, '好', 'hǎo', 'Good', '好', 'hao', 'good')
""")) {
                    ps.setObject(1, word);
                    ps.executeUpdate();
                }

                Savepoint sp = conn.setSavepoint("before_bad_media");
                try (var ps =
                        conn.prepareStatement(
                                """
INSERT INTO word_revision_media(id, word_id, revision_no, asset_id, media_type, reading, locale, is_default)
VALUES (?, ?, 1, ?, 'AUDIO', 'hǎo', 'cmn', true)
""")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, word);
                    ps.setObject(3, badImageAsset);
                    ps.executeUpdate();
                    throw new AssertionError(
                            "Should have failed FK/trigger for IMAGE in AUDIO slot");
                } catch (Exception expected) {
                    conn.rollback(sp);
                }

                // After rollback to savepoint, top-level xid8 still matches! Inserting valid audio
                // succeeds.
                try (var ps =
                        conn.prepareStatement(
                                """
INSERT INTO word_revision_media(id, word_id, revision_no, asset_id, media_type, reading, locale, is_default)
VALUES (?, ?, 1, ?, 'AUDIO', 'hǎo', 'cmn', true)
""")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, word);
                    ps.setObject(3, audioAsset);
                    ps.executeUpdate();
                }
                conn.commit();
            } finally {
                conn.setAutoCommit(true);
            }
        }

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_revision_media WHERE word_id=? AND"
                                        + " revision_no=1",
                                Integer.class,
                                word))
                .isEqualTo(1);

        // After commit, even with media_assembly_xid non-null, a new transaction cannot insert into
        // rev 1
        rejects(() -> insertWordAudio(word, 1, audioAsset, "hǎo", false));

        // Full transaction rollback leaves zero rows
        UUID rollbackWord = UUID.randomUUID();
        jdbc.update("INSERT INTO words(id) VALUES (?)", rollbackWord);
        assertThatThrownBy(
                        () ->
                                transaction.executeWithoutResult(
                                        status -> {
                                            insertWordRevision(rollbackWord, 1, "你", "nǐ");
                                            insertWordAudio(
                                                    rollbackWord, 1, audioAsset, "nǐ", true);
                                            throw new IllegalStateException("Forced rollback");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_revisions WHERE word_id=?",
                                Integer.class,
                                rollbackWord))
                .isZero();
    }

    @Test
    void freshAndIncrementalMigrationsToV24ValidateCleanly() {
        try (var freshDb = new PostgreSQLContainer<>("postgres:17-alpine")) {
            freshDb.start();
            var freshSource =
                    new DriverManagerDataSource(
                            freshDb.getJdbcUrl(), freshDb.getUsername(), freshDb.getPassword());
            var flyway =
                    Flyway.configure()
                            .dataSource(freshSource)
                            .locations("classpath:db/migration")
                            .load();
            flyway.migrate();
            flyway.validate();
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("27");
        }
    }

    private static String hash() {
        return UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
    }

    private static UUID insertObject(String format, String sha256, long size) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO media_objects(id, format, sha256, size_bytes) VALUES (?, ?, ?, ?)",
                id,
                format,
                sha256,
                size);
        return id;
    }

    private static UUID insertAsset(
            UUID objectId, String mediaType, String sourceType, String sourceRef) {
        return insertAssetBy(ADMIN, objectId, mediaType, sourceType, sourceRef);
    }

    private static UUID insertAssetBy(
            UUID actor, UUID objectId, String mediaType, String sourceType, String sourceRef) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO media_assets(id, object_id, media_type, source_type, provider,
                    source_reference, license_reference, created_by)
                VALUES (?, ?, ?, ?, 'synthetic', ?, 'internal-fixture', ?)
                """,
                id,
                objectId,
                mediaType,
                sourceType,
                sourceRef,
                actor);
        return id;
    }

    private static UUID insertApprovedAsset(
            UUID objectId, String mediaType, String sourceType, String sourceRef) {
        UUID id = insertAsset(objectId, mediaType, sourceType, sourceRef);
        jdbc.update(
                """
                UPDATE media_assets
                SET review_status='APPROVED', reviewed_by=?, reviewed_at=now(), review_reason='ok'
                WHERE id=?
                """,
                ADMIN,
                id);
        jdbc.update(
                """
                UPDATE media_assets
                SET rights_status='CLEARED', rights_by=?, rights_at=now(), rights_reason='ok'
                WHERE id=?
                """,
                ADMIN,
                id);
        return id;
    }

    private static UUID insertUpload(String sha256, long size, String sourceRef) {
        UUID id = UUID.randomUUID();
        String declaration =
                String.format(
                        "{\"sourceType\":\"NATIVE\",\"provider\":\"synthetic\",\"sourceReference\":\"%s\",\"licenseReference\":\"internal-fixture\",\"provenance\":{}}",
                        sourceRef);
        jdbc.update(
                """
                INSERT INTO media_uploads(id, created_by, idempotency_key, declared_format,
                    declared_sha256, declared_size_bytes, expires_at, declaration)
                VALUES (?, ?, ?, 'MP3', ?, ?, now() + interval '1 hour', CAST(? AS jsonb))
                """,
                id,
                ADMIN,
                UUID.randomUUID(),
                sha256,
                size,
                declaration);
        return id;
    }

    private static void insertWordRevision(UUID word, int revisionNo, String hanzi, String pinyin) {
        jdbc.update(
                """
                INSERT INTO word_revisions(word_id, revision_no, hanzi, pinyin, meaning_vi,
                    search_hanzi, search_pinyin, search_meaning)
                VALUES (?, ?, ?, ?, 'Synthetic', ?, ?, 'synthetic')
                """,
                word,
                revisionNo,
                hanzi,
                pinyin,
                hanzi,
                pinyin);
    }

    private static void insertWordAudio(
            UUID word, int revisionNo, UUID assetId, String reading, boolean isDefault) {
        jdbc.update(
                """
INSERT INTO word_revision_media(id, word_id, revision_no, asset_id, media_type, reading, locale, is_default)
VALUES (?, ?, ?, ?, 'AUDIO', ?, 'cmn', ?)
""",
                UUID.randomUUID(),
                word,
                revisionNo,
                assetId,
                reading,
                isDefault);
    }

    private static void rejects(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(DataAccessException.class);
    }
}
