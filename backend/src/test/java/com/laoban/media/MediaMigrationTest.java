package com.laoban.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.StorageKey;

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

import java.util.UUID;

@Testcontainers
class MediaMigrationTest {

    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final UUID ADMIN = UUID.randomUUID();
    private static final UUID OLD_WORD = UUID.randomUUID();
    private static final UUID OLD_CHARACTER = UUID.randomUUID();
    private static final UUID OLD_JOB = UUID.randomUUID();
    private static final UUID OLD_RELEASE = UUID.randomUUID();

    private static JdbcTemplate jdbc;
    private static TransactionTemplate transaction;

    @BeforeAll
    static void migrateV16Fixture() {
        var source =
                new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword());
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        Flyway.configure()
                .dataSource(source)
                .locations("classpath:db/migration")
                .target("16")
                .load()
                .migrate();

        jdbc.update(
                """
                INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at)
                VALUES (?, ?, 'synthetic-hash','ADMIN','ACTIVE',now())
                """,
                ADMIN,
                ADMIN + "@example.test");
        UUID curriculum = UUID.randomUUID();
        UUID level = UUID.randomUUID();
        UUID draft = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO curriculums(id,name,version) VALUES (?,?,'1')",
                curriculum,
                "Media fixture " + curriculum);
        jdbc.update(
                "INSERT INTO levels(id,curriculum_id,name,description,sort_order) VALUES"
                        + " (?,?,'Media fixture','',1)",
                level,
                curriculum);
        jdbc.update(
                "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                        + " (?,?,'release-1','PUBLISHED')",
                OLD_RELEASE,
                level);
        jdbc.update(
                "INSERT INTO catalog_releases(id,level_id,version,status) VALUES"
                        + " (?,?,'draft-1','DRAFT')",
                draft,
                level);
        jdbc.update(
                """
                INSERT INTO content_level_drafts(release_id,level_id,name,description,sort_order)
                VALUES (?,?,'Media fixture','',1)
                """,
                draft,
                level);
        jdbc.update("INSERT INTO words(id) VALUES (?)", OLD_WORD);
        appendWord(OLD_WORD, 1);
        jdbc.update(
                "INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,1)",
                OLD_RELEASE,
                OLD_WORD);
        jdbc.update(
                "INSERT INTO release_words(release_id,word_id,revision_no) VALUES (?,?,1)",
                draft,
                OLD_WORD);
        jdbc.update("INSERT INTO characters(id,hanzi) VALUES (?, '学')", OLD_CHARACTER);
        appendCharacter(OLD_CHARACTER, 1);
        jdbc.update(
                """
INSERT INTO content_import_jobs(id,actor_id,idempotency_key,payload_hash,draft_id,
    schema_version,mode,source_name,license_reference,status,total_items,valid_items,committed_items)
VALUES (?,?,?,?,?,'1.0','CREATE_ONLY','synthetic-media','internal','COMPLETED',1,1,1)
""",
                OLD_JOB,
                ADMIN,
                UUID.randomUUID(),
                "a".repeat(64),
                draft);
        jdbc.update(
                "INSERT INTO content_import_items(job_id,row_number,raw_data) VALUES"
                        + " (?,1,'{}'::jsonb)",
                OLD_JOB);
        jdbc.update(
                """
INSERT INTO word_source_mappings(source_name,source_id,word_id,revision_no,import_job_id,row_number)
VALUES ('synthetic-media','0001',?,1,?,1)
""",
                OLD_WORD,
                OLD_JOB);

        var flyway =
                Flyway.configure().dataSource(source).locations("classpath:db/migration").load();
        flyway.migrate();
        flyway.validate();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("31");
    }

    @Test
    void preservesExistingV16MappingAndPublishedRevisionAndSealsOldLinks() {
        assertThat(
                        jdbc.queryForObject(
                                """
SELECT word_id FROM word_source_mappings WHERE source_name='synthetic-media' AND source_id='0001'
""",
                                UUID.class))
                .isEqualTo(OLD_WORD);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT revision_no FROM release_words WHERE release_id=? AND"
                                        + " word_id=?",
                                Integer.class,
                                OLD_RELEASE,
                                OLD_WORD))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT hanzi FROM published_catalog_words WHERE release_id=? AND"
                                        + " word_id=?",
                                String.class,
                                OLD_RELEASE,
                                OLD_WORD))
                .isEqualTo("学习");
        assertThat(
                        jdbc.queryForObject(
                                """
SELECT media_assembly_xid IS NULL FROM word_revisions WHERE word_id=? AND revision_no=1
""",
                                Boolean.class,
                                OLD_WORD))
                .isTrue();
        UUID audio = approvedAsset(MediaFormat.MP3);
        rejects(() -> wordAudio(OLD_WORD, 1, audio, "xué xí", true));
        rejects(() -> characterAudio(OLD_CHARACTER, 1, audio, "xué", true));
    }

    @Test
    void storageIdentityMatchesAdapterAndKeepsProvenanceSeparate() {
        for (MediaFormat format : MediaFormat.values()) {
            String hash = hash();
            UUID object = object(format, hash, format.maxBytes());
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT storage_key FROM media_objects WHERE id=?",
                                    String.class,
                                    object))
                    .isEqualTo(new StorageKey(format, hash).relativePath());
            rejects(() -> object(format, hash, 1));
            rejects(() -> object(format, hash(), format.maxBytes() + 1));
            rejects(() -> object(format, hash(), 0));
        }
        rejects(() -> object(MediaFormat.MP3, "../unsafe", 10));
        UUID bytes = object(MediaFormat.MP3, hash(), 100);
        UUID a = asset(bytes, "AUDIO", "NATIVE", "fixture-source-a");
        UUID b = asset(bytes, "AUDIO", "NATIVE", "fixture-source-b");
        assertThat(a).isNotEqualTo(b);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM media_assets WHERE object_id=?",
                                Integer.class,
                                bytes))
                .isEqualTo(2);
        rejects(() -> asset(bytes, "IMAGE", "EXTERNAL", "wrong-type"));
        rejects(() -> jdbc.update("UPDATE media_objects SET size_bytes=101 WHERE id=?", bytes));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET license_reference='changed' WHERE id=?",
                                a));
        rejects(() -> jdbc.update("DELETE FROM media_assets WHERE id=?", a));
        rejects(() -> jdbc.update("DELETE FROM media_objects WHERE id=?", bytes));
    }

    @Test
    void uploadLifecycleChecksDeclarationAndTerminalStates() {
        String digest = hash();
        UUID object = object(MediaFormat.MP3, digest, 100);
        UUID asset = asset(object, "AUDIO", "NATIVE", "upload-source");
        UUID other = asset(object(MediaFormat.MP3, hash(), 100), "AUDIO", "NATIVE", "other-source");
        UUID upload = upload(digest, 100, UUID.randomUUID());
        rejects(() -> complete(upload, asset));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET declared_size_bytes=99 WHERE id=?",
                                upload));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='EXPIRED',terminal_at=now() WHERE"
                                        + " id=?",
                                upload));
        jdbc.update(
                "UPDATE media_uploads SET status='UPLOADED',uploaded_at=now() WHERE id=?", upload);
        rejects(() -> complete(upload, other));
        complete(upload, asset);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT asset_id FROM media_uploads WHERE id=?",
                                UUID.class,
                                upload))
                .isEqualTo(asset);
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET"
                                        + " status='UPLOADED',asset_id=NULL,terminal_at=NULL WHERE"
                                        + " id=?",
                                upload));
        rejects(() -> jdbc.update("DELETE FROM media_uploads WHERE id=?", upload));

        UUID key = UUID.randomUUID();
        UUID failed = upload(hash(), 12, key);
        rejects(() -> upload(hash(), 12, key));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='FAILED',terminal_at=now() WHERE"
                                        + " id=?",
                                failed));
        jdbc.update(
                "UPDATE media_uploads SET"
                    + " status='FAILED',terminal_at=now(),failure_code='CHECKSUM_MISMATCH' WHERE"
                    + " id=?",
                failed);
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET"
                                    + " status='UPLOADED',uploaded_at=now(),terminal_at=NULL,failure_code=NULL"
                                    + " WHERE id=?",
                                failed));
    }

    @Test
    void expiredUploadCannotAdvanceAndCanBeMarkedExpired() {
        UUID upload = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO media_uploads(id,created_by,idempotency_key,declared_format,declared_sha256,
    declared_size_bytes,expires_at,declaration)
VALUES (?,?,?,'MP3',?,100,clock_timestamp()+interval '1 second',
    '{"sourceType":"NATIVE","provider":"synthetic","sourceReference":"upload-source","licenseReference":"internal-fixture","provenance":{}}'::jsonb)
""",
                upload,
                ADMIN,
                UUID.randomUUID(),
                hash());
        jdbc.execute("SELECT pg_sleep(1.1)");
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_uploads SET status='UPLOADED',uploaded_at=now() WHERE"
                                        + " id=?",
                                upload));
        jdbc.update(
                "UPDATE media_uploads SET status='EXPIRED',terminal_at=now() WHERE id=?", upload);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM media_uploads WHERE id=?",
                                String.class,
                                upload))
                .isEqualTo("EXPIRED");
    }

    @Test
    void wordRevisionCanAssembleMultipleMediaButNeverMutateOrAppendLater() {
        UUID first = approvedAsset(MediaFormat.MP3);
        UUID second = approvedAsset(MediaFormat.MP3);
        UUID image = approvedAsset(MediaFormat.PNG);
        UUID word = word();
        transaction.executeWithoutResult(
                status -> {
                    appendWord(word, 1);
                    wordAudio(word, 1, first, "xué xí", true);
                    wordAudio(word, 1, second, "xué xí", false);
                    wordImage(word, 1, image, 0);
                });
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_revision_media WHERE word_id=?",
                                Integer.class,
                                word))
                .isEqualTo(3);
        rejects(() -> wordAudio(word, 1, approvedAsset(MediaFormat.MP3), "xué xí", false));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE word_revision_media SET is_default=false WHERE word_id=?",
                                word));
        rejects(() -> jdbc.update("DELETE FROM word_revision_media WHERE word_id=?", word));
        UUID duplicateWord = word();
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendWord(duplicateWord, 1);
                                    wordAudio(duplicateWord, 1, first, "xué xí", true);
                                    wordAudio(duplicateWord, 1, second, "xué xí", true);
                                }));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_revisions WHERE word_id=?",
                                Integer.class,
                                duplicateWord))
                .isZero();
        UUID duplicateImageWord = word();
        UUID otherImage = approvedAsset(MediaFormat.PNG);
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendWord(duplicateImageWord, 1);
                                    wordImage(duplicateImageWord, 1, image, 0);
                                    wordImage(duplicateImageWord, 1, otherImage, 0);
                                }));
    }

    @Test
    void rejectsUnapprovedWrongReadingAndWrongTypeAndPreservesArchivedLinks() {
        UUID object = object(MediaFormat.MP3, hash(), 100);
        UUID audio = asset(object, "AUDIO", "TTS", "synthetic-model");
        UUID word = word();
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendWord(word, 1);
                                    wordAudio(word, 1, audio, "xué xí", true);
                                }));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET review_status='APPROVED' WHERE id=?",
                                audio));
        jdbc.update(
                """
                UPDATE media_assets SET review_status='APPROVED',reviewed_by=?,reviewed_at=now(),
                    review_reason='synthetic review' WHERE id=?
                """,
                ADMIN,
                audio);
        // Quality-approved media can link without an optional rights decision.
        UUID pendingRightsWord = word();
        transaction.executeWithoutResult(
                status -> {
                    appendWord(pendingRightsWord, 1);
                    wordAudio(pendingRightsWord, 1, audio, "xué xí", true);
                });
        jdbc.update(
                "UPDATE media_assets SET"
                    + " rights_status='RESTRICTED',rights_by=?,rights_at=now(),rights_reason='fixture"
                    + " restriction' WHERE id=?",
                ADMIN,
                audio);
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendWord(word, 1);
                                    wordAudio(word, 1, audio, "xué xí", true);
                                }));
        clearRights(audio);
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendWord(word, 1);
                                    wordAudio(word, 1, audio, "wrong", true);
                                }));
        UUID image = approvedAsset(MediaFormat.PNG);
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendWord(word, 1);
                                    wordAudio(word, 1, image, "xué xí", true);
                                }));
        transaction.executeWithoutResult(
                status -> {
                    appendWord(word, 1);
                    wordAudio(word, 1, audio, "xué xí", true);
                });
        jdbc.update(
                "UPDATE media_assets SET status='ARCHIVED',archived_by=?,archived_at=now() WHERE"
                        + " id=?",
                ADMIN,
                audio);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM word_revision_media WHERE asset_id=?",
                                Integer.class,
                                audio))
                .isEqualTo(2);
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendWord(word, 2);
                                    wordAudio(word, 2, audio, "xué xí", true);
                                }));
        rejects(
                () ->
                        jdbc.update(
                                "UPDATE media_assets SET"
                                        + " status='READY',archived_by=NULL,archived_at=NULL WHERE"
                                        + " id=?",
                                audio));
    }

    @Test
    void characterReadingAndStrokeSlotsAreConstrained() {
        UUID first = approvedAsset(MediaFormat.MP3);
        UUID second = approvedAsset(MediaFormat.MP3);
        UUID stroke = approvedAsset(MediaFormat.HANZI_WRITER_JSON);
        UUID otherStroke = approvedAsset(MediaFormat.HANZI_WRITER_JSON);
        UUID character = OLD_CHARACTER;
        transaction.executeWithoutResult(
                status -> {
                    appendCharacter(character, 2);
                    characterAudio(character, 2, first, "xué", true);
                    characterAudio(character, 2, second, "xiào", true);
                    characterStroke(character, 2, stroke);
                });
        assertThat(
                        jdbc.queryForObject(
                                """
SELECT count(*) FROM character_revision_media WHERE character_id=? AND revision_no=2
""",
                                Integer.class,
                                character))
                .isEqualTo(3);
        rejects(() -> characterStroke(character, 2, otherStroke));
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendCharacter(character, 3);
                                    characterAudio(character, 3, first, "nǐ", true);
                                }));
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendCharacter(character, 3);
                                    characterAudio(character, 3, first, "xué", true);
                                    characterAudio(character, 3, second, "xué", true);
                                }));
        rejects(
                () ->
                        transaction.executeWithoutResult(
                                status -> {
                                    appendCharacter(character, 3);
                                    characterStroke(character, 3, stroke);
                                    characterStroke(character, 3, otherStroke);
                                }));
        rejects(
                () ->
                        jdbc.update(
                                "DELETE FROM character_revision_media WHERE character_id=? AND"
                                        + " revision_no=2",
                                character));
    }

    private static void rejects(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOf(DataAccessException.class);
    }

    private static String hash() {
        return UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
    }

    private static UUID object(MediaFormat format, String digest, long bytes) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO media_objects(id,format,sha256,size_bytes) VALUES (?,?,?,?)",
                id,
                format.name(),
                digest,
                bytes);
        return id;
    }

    private static UUID asset(UUID object, String kind, String source, String reference) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO media_assets(id,object_id,media_type,source_type,provider,source_reference,license_reference,created_by)
VALUES (?,?,?,?,'synthetic',?,'internal-fixture',?)
""",
                id,
                object,
                kind,
                source,
                reference,
                ADMIN);
        return id;
    }

    private static UUID approvedAsset(MediaFormat format) {
        String kind =
                switch (format) {
                    case MP3 -> "AUDIO";
                    case HANZI_WRITER_JSON -> "STROKE_DATA";
                    default -> "IMAGE";
                };
        UUID id = asset(object(format, hash(), 100), kind, "EXTERNAL", "synthetic-asset");
        jdbc.update(
                """
                UPDATE media_assets SET review_status='APPROVED',reviewed_by=?,reviewed_at=now(),
                    review_reason='synthetic review' WHERE id=?
                """,
                ADMIN,
                id);
        clearRights(id);
        return id;
    }

    private static void clearRights(UUID asset) {
        jdbc.update(
                """
                UPDATE media_assets SET rights_status='CLEARED',rights_by=?,rights_at=now(),
                    rights_reason='internal synthetic fixture' WHERE id=?
                """,
                ADMIN,
                asset);
    }

    private static UUID upload(String hash, long bytes, UUID key) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
INSERT INTO media_uploads(id,created_by,idempotency_key,declared_format,declared_sha256,
    declared_size_bytes,expires_at,declaration)
VALUES (?,?,?,'MP3',?,?,now()+interval '1 hour',
    '{"sourceType":"NATIVE","provider":"synthetic","sourceReference":"upload-source","licenseReference":"internal-fixture","provenance":{}}'::jsonb)
""",
                id,
                ADMIN,
                key,
                hash,
                bytes);
        return id;
    }

    private static void complete(UUID upload, UUID asset) {
        jdbc.update(
                "UPDATE media_uploads SET status='COMPLETED',terminal_at=now(),asset_id=? WHERE"
                        + " id=?",
                asset,
                upload);
    }

    private static UUID word() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO words(id) VALUES (?)", id);
        return id;
    }

    private static void appendWord(UUID word, int revision) {
        jdbc.update(
                """
INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning)
VALUES (?,?,'学习','xué xí','Synthetic','学习','xuexi','synthetic')
""",
                word,
                revision);
    }

    private static void appendCharacter(UUID character, int revision) {
        jdbc.update(
                """
INSERT INTO character_revisions(character_id,revision_no,readings,meaning_vi,created_by)
VALUES (?,?,'[{"pinyin":"xué","meaningVi":"Synthetic"},{"pinyin":"xiào","meaningVi":"Synthetic"}]'::jsonb,'Synthetic',?)
""",
                character,
                revision,
                ADMIN);
    }

    private static void wordAudio(
            UUID word, int revision, UUID asset, String reading, boolean primary) {
        jdbc.update(
                """
INSERT INTO word_revision_media(id,word_id,revision_no,asset_id,media_type,reading,locale,is_default)
VALUES (?,?,?,?,'AUDIO',?,'cmn',?)
""",
                UUID.randomUUID(),
                word,
                revision,
                asset,
                reading,
                primary);
    }

    private static void wordImage(UUID word, int revision, UUID asset, int position) {
        jdbc.update(
                """
                INSERT INTO word_revision_media(id,word_id,revision_no,asset_id,media_type,position)
                VALUES (?,?,?,?,'IMAGE',?)
                """,
                UUID.randomUUID(),
                word,
                revision,
                asset,
                position);
    }

    private static void characterAudio(
            UUID character, int revision, UUID asset, String reading, boolean primary) {
        jdbc.update(
                """
INSERT INTO character_revision_media(id,character_id,revision_no,asset_id,media_type,reading,locale,is_default)
VALUES (?,?,?,?,'AUDIO',?,'cmn',?)
""",
                UUID.randomUUID(),
                character,
                revision,
                asset,
                reading,
                primary);
    }

    private static void characterStroke(UUID character, int revision, UUID asset) {
        jdbc.update(
                """
INSERT INTO character_revision_media(id,character_id,revision_no,asset_id,media_type,stroke_version)
VALUES (?,?,?,?,'STROKE_DATA','synthetic-v1')
""",
                UUID.randomUUID(),
                character,
                revision,
                asset);
    }
}
