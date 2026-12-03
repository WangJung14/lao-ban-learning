package com.laoban.media;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.media.application.model.MediaRecords.AssetFilter;
import com.laoban.media.application.model.MediaRecords.CharacterLink;
import com.laoban.media.application.model.MediaRecords.OwnerType;
import com.laoban.media.application.model.MediaRecords.WordLink;
import com.laoban.media.domain.MediaAssetState;
import com.laoban.media.domain.MediaDeclaration;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.MediaType;
import com.laoban.media.domain.MediaUploadStatus;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.domain.StoredObject;
import com.laoban.media.infrastructure.persistence.JdbcMediaRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class JdbcMediaRepositoryTest {

    @Container
    static final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final UUID ADMIN = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static JdbcTemplate jdbc;
    private static TransactionTemplate transaction;
    private static JdbcMediaRepository repository;

    @BeforeAll
    static void setup() {
        var source = new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        repository = new JdbcMediaRepository(jdbc, new ObjectMapper());
        for (UUID actor : new UUID[]{ADMIN, OTHER}) {
            jdbc.update("""
                INSERT INTO identity_users(id,email,password_hash,role,status,email_verified_at)
                VALUES (?,?,'synthetic','ADMIN','ACTIVE',now())
                """, actor, actor + "@example.test");
        }
    }

    @Test
    void objectConflictNeverResolvesToAnUnrelatedPrimaryKey() {
        UUID id = UUID.randomUUID();
        var first = declaration(MediaFormat.MP3, "first", "{}").object();
        var second = declaration(MediaFormat.MP3, "second", "{}").object();
        assertThat(repository.insertObject(id, first)).isTrue();
        assertThat(repository.insertObject(id, second)).isFalse();
        assertThat(repository.object(second.key())).isEmpty();
        assertThat(repository.object(first.key()).orElseThrow().id()).isEqualTo(id);
        UUID retry = UUID.randomUUID();
        assertThat(repository.insertObject(retry, second)).isTrue();
        assertThat(repository.object(second.key()).orElseThrow().id()).isEqualTo(retry);
    }

    @Test
    void idempotencyIsActorScopedAndComparesStructuralMetadata() {
        var declaration = declaration(MediaFormat.MP3, "source-a", "{\"voice\":\"fixture\",\"version\":1}");
        UUID id = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        assertThat(repository.insertUpload(id, ADMIN, key, declaration)).isTrue();
        assertThat(repository.insertUpload(UUID.randomUUID(), ADMIN, key, declaration)).isFalse();
        var saved = repository.uploadByKey(ADMIN, key).orElseThrow();
        assertThat(saved.id()).isEqualTo(id);
        assertThat(saved.status()).isEqualTo(MediaUploadStatus.INITIATED);
        assertThat(saved.object()).isEqualTo(declaration.object());
        assertThat(saved.declaration().sourceReference()).isEqualTo("source-a");
        var reordered = new MediaDeclaration(declaration.object(), declaration.sourceType(),
            declaration.provider(), declaration.sourceReference(), declaration.licenseReference(),
            "{\"version\":1,\"voice\":\"fixture\"}");
        assertThat(repository.matchesDeclaration(id, reordered)).isTrue();
        var changed = new MediaDeclaration(declaration.object(), declaration.sourceType(),
            declaration.provider(), "source-b", declaration.licenseReference(), "{}");
        assertThat(repository.matchesDeclaration(id, changed)).isFalse();
        assertThat(repository.uploadByKey(OTHER, key)).isEmpty();
        assertThat(repository.insertUpload(UUID.randomUUID(), OTHER, key, declaration)).isTrue();
    }

    @Test
    void finalizationIsTransactionalAndUsesOnePhysicalObjectWithSeparateAssets() {
        var declaration = declaration(MediaFormat.MP3, "source-a", "{}");
        UUID upload = UUID.randomUUID();
        repository.insertUpload(upload, ADMIN, UUID.randomUUID(), declaration);
        assertThat(repository.markUploaded(upload)).isTrue();
        assertThat(repository.markUploaded(upload)).isFalse();
        UUID object = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        transaction.executeWithoutResult(status -> {
            assertThat(repository.upload(upload, true).orElseThrow().status()).isEqualTo(MediaUploadStatus.UPLOADED);
            assertThat(repository.insertObject(object, declaration.object())).isTrue();
            repository.insertAsset(asset, object, ADMIN, declaration);
            assertThat(repository.complete(upload, asset)).isTrue();
        });
        assertThat(repository.complete(upload, asset)).isFalse();
        assertThat(repository.upload(upload, false).orElseThrow().assetId()).isEqualTo(asset);
        assertThat(repository.asset(asset, false).orElseThrow().state()).isEqualTo(MediaAssetState.pending());
        assertThat(repository.insertObject(UUID.randomUUID(), declaration.object())).isFalse();
        assertThat(repository.object(declaration.object().key()).orElseThrow().id()).isEqualTo(object);
        var otherDeclaration = new MediaDeclaration(declaration.object(), declaration.sourceType(),
            declaration.provider(), "different-source", declaration.licenseReference(), "{}");
        UUID otherAsset = UUID.randomUUID();
        repository.insertAsset(otherAsset, object, ADMIN, otherDeclaration);
        assertThat(repository.asset(otherAsset, false).orElseThrow().declaration().sourceReference())
            .isEqualTo("different-source");
        UUID secondUpload = UUID.randomUUID();
        repository.insertUpload(secondUpload, ADMIN, UUID.randomUUID(), declaration);
        repository.markUploaded(secondUpload);
        assertThatThrownBy(() -> repository.complete(secondUpload, otherAsset)).isInstanceOf(DataAccessException.class);
        assertThat(repository.upload(secondUpload, false).orElseThrow().status()).isEqualTo(MediaUploadStatus.UPLOADED);
    }

    @Test
    void staleAssetDecisionsDoNotOverwriteCurrentVersionAndFilteringWorks() {
        var declaration = declaration(MediaFormat.MP3, "fixture", "{}");
        UUID asset = createAsset(declaration);
        assertThat(repository.review(asset, 1, ADMIN, MediaAssetState.Review.APPROVED, "review")).isTrue();
        assertThat(repository.rights(asset, 1, OTHER, MediaAssetState.Rights.CLEARED, "stale")).isFalse();
        assertThat(repository.rights(asset, 2, OTHER, MediaAssetState.Rights.CLEARED, "fixture rights")).isTrue();
        var current = repository.asset(asset, false).orElseThrow();
        assertThat(current.rowVersion()).isEqualTo(3);
        assertThat(current.state().linkable()).isTrue();
        assertThat(current.reviewedBy()).isEqualTo(ADMIN);
        assertThat(current.rightsBy()).isEqualTo(OTHER);
        var page = repository.assets(new AssetFilter(MediaType.AUDIO, MediaAssetState.Status.READY,
            MediaAssetState.Review.APPROVED, MediaAssetState.Rights.CLEARED, declaration.object().key().sha256()), 0, 1);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(1);
        assertThat(page.items()).extracting(row -> row.id()).containsExactly(asset);
        assertThat(repository.archive(asset, 2, ADMIN)).isFalse();
        assertThat(repository.archive(asset, 3, ADMIN)).isTrue();
        assertThat(repository.review(asset, 4, ADMIN, MediaAssetState.Review.REJECTED, "late")).isFalse();
        assertThat(repository.asset(asset, false).orElseThrow().state().status()).isEqualTo(MediaAssetState.Status.ARCHIVED);
    }

    @Test
    void revisionLinksAreReadBackAndReferencesArePaginated() {
        UUID audio = createAsset(declaration(MediaFormat.MP3, "fixture", "{}"));
        repository.review(audio, 1, ADMIN, MediaAssetState.Review.APPROVED, "fixture");
        repository.rights(audio, 2, ADMIN, MediaAssetState.Rights.CLEARED, "fixture");
        UUID word = UUID.randomUUID();
        UUID character = UUID.randomUUID();
        var wordLink = new WordLink(UUID.randomUUID(), word, 1, audio, MediaType.AUDIO,
            "xué", "cmn", true, null, null);
        var characterLink = new CharacterLink(UUID.randomUUID(), character, 1, audio, MediaType.AUDIO,
            "xué", "cmn", true, null);
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO words(id) VALUES (?)", word);
            jdbc.update("""
                INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning)
                VALUES (?,1,'学','xué','Synthetic','学','xue','synthetic')
                """, word);
            jdbc.update("INSERT INTO characters(id,hanzi) VALUES (?,'学')", character);
            jdbc.update("""
                INSERT INTO character_revisions(character_id,revision_no,readings,meaning_vi,created_by)
                VALUES (?,1,'[{"pinyin":"xué","meaningVi":"Synthetic"}]'::jsonb,'Synthetic',?)
                """, character, ADMIN);
            repository.insertWordLink(wordLink);
            repository.insertCharacterLink(characterLink);
        });
        assertThat(repository.wordLinks(word, 1)).containsExactly(wordLink);
        assertThat(repository.characterLinks(character, 1)).containsExactly(characterLink);
        var first = repository.references(audio, 0, 1);
        var second = repository.references(audio, 1, 1);
        assertThat(first.totalElements()).isEqualTo(2);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.items().getFirst().ownerType()).isEqualTo(OwnerType.CHARACTER);
        assertThat(second.items().getFirst().ownerType()).isEqualTo(OwnerType.WORD);
        assertThatThrownBy(() -> repository.insertWordLink(new WordLink(UUID.randomUUID(), word, 1,
            audio, MediaType.AUDIO, "xué", "cmn", false, null, null))).isInstanceOf(DataAccessException.class);
        repository.archive(audio, 3, ADMIN);
        assertThat(repository.references(audio, 0, 10).totalElements()).isEqualTo(2);
    }

    @Test
    void failedCompletionRollsBackMetadataAndRejectsMalformedProvenance() {
        var declaration = declaration(MediaFormat.MP3, "fixture", "{}");
        UUID upload = UUID.randomUUID();
        repository.insertUpload(upload, ADMIN, UUID.randomUUID(), declaration);
        repository.markUploaded(upload);
        UUID object = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            repository.insertObject(object, declaration.object());
            repository.insertAsset(asset, object, ADMIN, declaration);
            repository.complete(upload, asset);
            throw new IllegalStateException("synthetic rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(repository.object(declaration.object().key())).isEmpty();
        assertThat(repository.asset(asset, false)).isEmpty();
        assertThat(repository.upload(upload, false).orElseThrow().status()).isEqualTo(MediaUploadStatus.UPLOADED);
        assertThat(repository.fail(upload, "SYNTHETIC_FAILURE")).isTrue();
        assertThat(repository.fail(upload, "SYNTHETIC_FAILURE")).isFalse();
        assertThat(repository.expire(upload)).isFalse();

        for (String raw : new String[]{"[]", "{} {}", "{broken", "{\"data\":\"" + "x".repeat(17000) + "\"}"}) {
            var invalid = new MediaDeclaration(declaration.object(), declaration.sourceType(),
                declaration.provider(), declaration.sourceReference(), declaration.licenseReference(), raw);
            assertThatThrownBy(() -> repository.insertUpload(UUID.randomUUID(), ADMIN, UUID.randomUUID(), invalid))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static UUID createAsset(MediaDeclaration declaration) {
        UUID object = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        repository.insertObject(object, declaration.object());
        repository.insertAsset(asset, object, ADMIN, declaration);
        return asset;
    }

    private static MediaDeclaration declaration(MediaFormat format, String reference, String provenance) {
        String hash = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        return new MediaDeclaration(new StoredObject(new StorageKey(format, hash), 100),
            MediaDeclaration.SourceType.NATIVE, "synthetic", reference, "internal-fixture", provenance);
    }

    @Test
    void characterLinksOnlyAssembledInCreatingTransaction() {
        UUID word = UUID.randomUUID(), character = UUID.randomUUID();
        jdbc.update("INSERT INTO characters(id,hanzi) VALUES (?,'𠀀')", character);
        jdbc.update("""
            INSERT INTO character_revisions(character_id,revision_no,readings,meaning_vi,created_by)
            VALUES (?,1,'[{"pinyin":"hē","meaningVi":"Synthetic"}]'::jsonb,'Synthetic',?)
            """, character, ADMIN);
        jdbc.update("INSERT INTO words(id) VALUES (?)", word);
        String link = """
            INSERT INTO word_character_links(word_id,revision_no,position,character_id,character_revision_no,reading)
            VALUES (?,1,?,?,1,'hē')
            """;
        transaction.executeWithoutResult(status -> {
            jdbc.update("""
                INSERT INTO word_revisions(word_id,revision_no,hanzi,pinyin,meaning_vi,search_hanzi,search_pinyin,search_meaning)
                VALUES (?,1,'𠀀𠀀','hē hē','Synthetic','𠀀𠀀','hehe','synthetic')
                """, word);
            jdbc.update(link, word, 0, character);
        });
        assertThatThrownBy(() -> jdbc.update(link, word, 1, character))
            .isInstanceOf(DataAccessException.class).hasMessageContaining("sealed");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM word_character_links WHERE word_id=?", Integer.class, word))
            .isEqualTo(1);
    }
}
