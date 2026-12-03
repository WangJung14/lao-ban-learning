package com.laoban.media.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laoban.media.application.model.MediaRecords.AssetFilter;
import com.laoban.media.application.model.MediaRecords.AssetRow;
import com.laoban.media.application.model.MediaRecords.CharacterLink;
import com.laoban.media.application.model.MediaRecords.ObjectRow;
import com.laoban.media.application.model.MediaRecords.OwnerType;
import com.laoban.media.application.model.MediaRecords.Page;
import com.laoban.media.application.model.MediaRecords.Reference;
import com.laoban.media.application.model.MediaRecords.UploadRow;
import com.laoban.media.application.model.MediaRecords.WordLink;
import com.laoban.media.application.port.out.MediaRepository;
import com.laoban.media.domain.MediaAssetState;
import com.laoban.media.domain.MediaDeclaration;
import com.laoban.media.domain.MediaFormat;
import com.laoban.media.domain.MediaType;
import com.laoban.media.domain.MediaUploadStatus;
import com.laoban.media.domain.StorageKey;
import com.laoban.media.domain.StoredObject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcMediaRepository implements MediaRepository {

    private static final String ASSET_SELECT = """
        SELECT a.*, o.format, o.sha256, o.size_bytes, o.created_at AS object_created_at
        FROM media_assets a JOIN media_objects o ON o.id = a.object_id
        """;
    public static final String COVERAGE_SQL = """
            WITH w AS NOT MATERIALIZED (SELECT word_id,revision_no FROM release_words WHERE release_id=?),
            c AS (SELECT DISTINCT l.character_id,l.character_revision_no FROM word_character_links l
                JOIN w ON w.word_id=l.word_id AND w.revision_no=l.revision_no),
            eligible AS NOT MATERIALIZED (SELECT id,source_type FROM media_assets
                WHERE status='READY' AND review_status='APPROVED' AND rights_status<>'RESTRICTED'),
            wm AS (SELECT m.*,a.source_type FROM word_revision_media m JOIN w USING(word_id,revision_no)
                JOIN eligible a ON a.id=m.asset_id),
            cm AS (SELECT m.* FROM character_revision_media m JOIN c
                ON c.character_id=m.character_id AND c.character_revision_no=m.revision_no
                JOIN eligible a ON a.id=m.asset_id)
            , word_counts AS (
                SELECT count(DISTINCT word_id) FILTER (WHERE media_type='AUDIO') AS audio,
                    count(DISTINCT word_id) FILTER (WHERE media_type='AUDIO' AND is_default) AS defaults,
                    count(DISTINCT word_id) FILTER (WHERE media_type='AUDIO' AND is_default AND source_type='NATIVE') AS native_defaults,
                    count(DISTINCT word_id) FILTER (WHERE media_type='AUDIO' AND is_default AND source_type='TTS') AS tts_defaults,
                    count(DISTINCT word_id) FILTER (WHERE media_type='IMAGE') AS images FROM wm
            ), char_counts AS (
                SELECT count(DISTINCT (character_id,revision_no)) FILTER (WHERE media_type='STROKE_DATA') AS strokes,
                    count(DISTINCT (character_id,revision_no)) FILTER (WHERE media_type='AUDIO') AS audio FROM cm
            )
            SELECT (SELECT count(*) FROM w), wc.audio,wc.defaults,wc.native_defaults,wc.tts_defaults,wc.images,
                (SELECT count(*) FROM c),cc.strokes,cc.audio FROM word_counts wc CROSS JOIN char_counts cc
            """;
    private static final String REFERENCES = """
        SELECT 'WORD' AS owner_type, word_id AS owner_id, revision_no, id AS link_id, media_type
        FROM word_revision_media WHERE asset_id = ?
        UNION ALL
        SELECT 'CHARACTER' AS owner_type, character_id AS owner_id, revision_no, id AS link_id, media_type
        FROM character_revision_media WHERE asset_id = ?
        """;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public JdbcMediaRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public boolean insertUpload(UUID id, UUID actor, UUID key, MediaDeclaration declaration) {
        var object = declaration.object();
        return jdbc.update("""
            INSERT INTO media_uploads(id,created_by,idempotency_key,declared_format,
                declared_sha256,declared_size_bytes,expires_at,declaration)
            VALUES (?,?,?,?,?,?,now()+interval '1 hour',CAST(? AS jsonb))
            ON CONFLICT(created_by,idempotency_key) DO NOTHING
            """, id, actor, key, object.key().format().name(), object.key().sha256(),
            object.sizeBytes(), declarationJson(declaration)) == 1;
    }

    @Override
    public Optional<UploadRow> upload(UUID id, boolean lock) {
        return jdbc.query("SELECT * FROM media_uploads WHERE id=?" + (lock ? " FOR UPDATE" : ""),
            this::mapUpload, id).stream().findFirst();
    }

    @Override
    public Optional<UploadRow> uploadByKey(UUID actor, UUID key) {
        return jdbc.query("SELECT * FROM media_uploads WHERE created_by=? AND idempotency_key=?",
            this::mapUpload, actor, key).stream().findFirst();
    }

    @Override
    public boolean matchesDeclaration(UUID upload, MediaDeclaration declaration) {
        var object = declaration.object();
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM media_uploads WHERE id=? AND declared_format=?
                AND declared_sha256=? AND declared_size_bytes=? AND declaration=CAST(? AS jsonb))
            """, Boolean.class, upload, object.key().format().name(), object.key().sha256(),
            object.sizeBytes(), declarationJson(declaration)));
    }

    @Override
    public boolean markUploaded(UUID upload) {
        return jdbc.update("""
            WITH tick AS MATERIALIZED (SELECT clock_timestamp() AS t)
            UPDATE media_uploads SET status='UPLOADED', uploaded_at=tick.t FROM tick
            WHERE id=? AND status='INITIATED' AND declaration IS NOT NULL AND expires_at>tick.t
            """, upload) == 1;
    }

    @Override
    public boolean complete(UUID upload, UUID asset) {
        return jdbc.update("""
            WITH tick AS MATERIALIZED (SELECT clock_timestamp() AS t)
            UPDATE media_uploads SET status='COMPLETED',terminal_at=tick.t,asset_id=? FROM tick
            WHERE id=? AND status='UPLOADED' AND declaration IS NOT NULL AND expires_at>tick.t
            """, asset, upload) == 1;
    }

    @Override
    public boolean fail(UUID upload, String code) {
        return jdbc.update("""
            UPDATE media_uploads SET status='FAILED',terminal_at=clock_timestamp(),failure_code=?
            WHERE id=? AND status IN ('INITIATED','UPLOADED')
            """, code, upload) == 1;
    }

    @Override
    public boolean expire(UUID upload) {
        return jdbc.update("""
            UPDATE media_uploads SET status='EXPIRED',terminal_at=clock_timestamp()
            WHERE id=? AND status IN ('INITIATED','UPLOADED') AND expires_at<=statement_timestamp()
            """, upload) == 1;
    }

    @Override
    public List<UUID> cleanupCandidates(UUID after, int limit) {
        return jdbc.query("""
            SELECT id FROM media_uploads
            WHERE id > ? AND (status IN ('COMPLETED','FAILED','EXPIRED') OR expires_at <= statement_timestamp())
            ORDER BY id LIMIT ?
            """, (row, index) -> uuid(row, "id"), after, limit);
    }

    @Override
    public boolean insertObject(UUID id, StoredObject object) {
        // Both (format, sha256) and the generated storage_key are unique.
        // A concurrent insert can conflict on either index. Resolve the
        // canonical object by its exact key after this statement returns.
        return jdbc.update("""
            INSERT INTO media_objects(id,format,sha256,size_bytes) VALUES (?,?,?,?)
            ON CONFLICT DO NOTHING
            """, id, object.key().format().name(), object.key().sha256(), object.sizeBytes()) == 1;
    }

    @Override
    public Optional<ObjectRow> object(StorageKey key) {
        return jdbc.query("SELECT * FROM media_objects WHERE format=? AND sha256=?",
            (row, index) -> new ObjectRow(uuid(row, "id"), object(row, ""), instant(row, "created_at")),
            key.format().name(), key.sha256()).stream().findFirst();
    }

    @Override
    public void insertAsset(UUID id, UUID object, UUID actor, MediaDeclaration declaration) {
        int inserted = jdbc.update("""
            INSERT INTO media_assets(id,object_id,media_type,source_type,provider,source_reference,
                license_reference,provenance,created_by)
            SELECT ?,o.id,o.media_type,?,?,?,?,CAST(? AS jsonb),? FROM media_objects o
            WHERE o.id=? AND o.format=? AND o.sha256=? AND o.size_bytes=?
            """, id, declaration.sourceType().name(), declaration.provider(), declaration.sourceReference(),
            declaration.licenseReference(), provenance(declaration).toString(), actor, object,
            declaration.object().key().format().name(), declaration.object().key().sha256(),
            declaration.object().sizeBytes());
        if (inserted != 1) {
            throw new IllegalArgumentException("Media object differs from declaration");
        }
    }

    @Override
    public Optional<AssetRow> asset(UUID id, boolean lock) {
        return jdbc.query(ASSET_SELECT + " WHERE a.id=?" + (lock ? " FOR UPDATE OF a" : ""),
            this::mapAsset, id).stream().findFirst();
    }

    @Override
    public Optional<AssetRow> assetForPreview(UUID id) {
        return jdbc.query(ASSET_SELECT + " WHERE a.id=? FOR SHARE OF a",
            this::mapAsset, id).stream().findFirst();
    }

    @Override
    public Page<AssetRow> assets(AssetFilter filter, int page, int size) {
        checkPage(page, size);
        var where = new StringBuilder(" WHERE true");
        var args = new ArrayList<Object>();
        if (filter != null) {
            appendFilter(where, args, "a.media_type", filter.mediaType());
            appendFilter(where, args, "a.status", filter.status());
            appendFilter(where, args, "a.review_status", filter.review());
            appendFilter(where, args, "a.rights_status", filter.rights());
            if (filter.sha256() != null) {
                if (!filter.sha256().matches("[0-9a-f]{64}")) {
                    throw new IllegalArgumentException("Invalid SHA-256 filter");
                }
                where.append(" AND o.sha256=?");
                args.add(filter.sha256());
            }
        }
        long total = jdbc.queryForObject("SELECT count(*) FROM media_assets a JOIN media_objects o ON o.id=a.object_id"
            + where, Long.class, args.toArray());
        args.add(size);
        args.add((long) page * size);
        var rows = jdbc.query(ASSET_SELECT + where + " ORDER BY a.created_at DESC,a.id LIMIT ? OFFSET ?",
            this::mapAsset, args.toArray());
        return new Page<>(rows, page, size, total);
    }

    private static void appendFilter(StringBuilder sql, List<Object> args, String column, Enum<?> value) {
        if (value != null) {
            sql.append(" AND ").append(column).append("=?");
            args.add(value.name());
        }
    }

    @Override
    public boolean review(UUID asset, long expectedVersion, UUID actor, MediaAssetState.Review decision, String reason) {
        if (decision == null || decision == MediaAssetState.Review.PENDING_REVIEW) {
            throw new IllegalArgumentException("Explicit review decision required");
        }
        return jdbc.update("""
            UPDATE media_assets SET review_status=?,reviewed_by=?,reviewed_at=clock_timestamp(),review_reason=?
            WHERE id=? AND row_version=? AND status='READY'
            """, decision.name(), actor, reason, asset, expectedVersion) == 1;
    }

    @Override
    public boolean rights(UUID asset, long expectedVersion, UUID actor, MediaAssetState.Rights decision, String reason) {
        if (decision == null || decision == MediaAssetState.Rights.PENDING) {
            throw new IllegalArgumentException("Explicit rights decision required");
        }
        return jdbc.update("""
            UPDATE media_assets SET rights_status=?,rights_by=?,rights_at=clock_timestamp(),rights_reason=?
            WHERE id=? AND row_version=? AND status='READY'
            """, decision.name(), actor, reason, asset, expectedVersion) == 1;
    }

    @Override
    public boolean archive(UUID asset, long expectedVersion, UUID actor) {
        return jdbc.update("""
            UPDATE media_assets SET status='ARCHIVED',archived_by=?,archived_at=clock_timestamp()
            WHERE id=? AND row_version=? AND status='READY'
            """, actor, asset, expectedVersion) == 1;
    }

    @Override
    public Page<Reference> references(UUID asset, int page, int size) {
        checkPage(page, size);
        long total = jdbc.queryForObject("SELECT count(*) FROM (" + REFERENCES + ") r",
            Long.class, asset, asset);
        var rows = jdbc.query("SELECT * FROM (" + REFERENCES + ") r ORDER BY owner_type,owner_id,revision_no,link_id LIMIT ? OFFSET ?",
            (row, index) -> new Reference(OwnerType.valueOf(row.getString("owner_type")),
                uuid(row, "owner_id"), row.getInt("revision_no"), uuid(row, "link_id"),
                MediaType.valueOf(row.getString("media_type"))), asset, asset, size, (long) page * size);
        return new Page<>(rows, page, size, total);
    }

    @Override
    public com.laoban.media.application.model.MediaCoverage coverage(UUID level, UUID draft) {
        return jdbc.queryForObject(COVERAGE_SQL,(row,index)->new com.laoban.media.application.model.MediaCoverage(level,draft,
                row.getLong(1),row.getLong(2),row.getLong(3),row.getLong(4),row.getLong(5),
                row.getLong(6),row.getLong(7),row.getLong(8),row.getLong(9)),draft);
    }

    @Override
    public List<WordLink> wordLinks(UUID word, int revision) {
        return jdbc.query("""
            SELECT * FROM word_revision_media WHERE word_id=? AND revision_no=?
            ORDER BY media_type,is_default DESC,position NULLS LAST,id
            """, (row, index) -> new WordLink(uuid(row,"id"), uuid(row,"word_id"), row.getInt("revision_no"),
                uuid(row,"asset_id"), MediaType.valueOf(row.getString("media_type")),
                row.getString("reading"), row.getString("locale"), row.getBoolean("is_default"),
                row.getObject("position", Integer.class), row.getString("alt_text")), word, revision);
    }

    @Override
    public List<CharacterLink> characterLinks(UUID character, int revision) {
        return jdbc.query("""
            SELECT * FROM character_revision_media WHERE character_id=? AND revision_no=?
            ORDER BY media_type,reading,is_default DESC,id
            """, (row, index) -> new CharacterLink(uuid(row,"id"), uuid(row,"character_id"),
                row.getInt("revision_no"), uuid(row,"asset_id"), MediaType.valueOf(row.getString("media_type")),
                row.getString("reading"), row.getString("locale"), row.getBoolean("is_default"),
                row.getString("stroke_version")), character, revision);
    }

    @Override
    public void insertWordLink(WordLink link) {
        jdbc.update("""
            INSERT INTO word_revision_media(id,word_id,revision_no,asset_id,media_type,reading,locale,
                is_default,position,alt_text) VALUES (?,?,?,?,?,?,?,?,?,?)
            """, link.id(), link.wordId(), link.revisionNo(), link.assetId(), link.mediaType().name(),
            link.reading(), link.locale(), link.isDefault(), link.position(), link.altText());
    }

    @Override
    public void insertCharacterLink(CharacterLink link) {
        jdbc.update("""
            INSERT INTO character_revision_media(id,character_id,revision_no,asset_id,media_type,reading,
                locale,is_default,stroke_version) VALUES (?,?,?,?,?,?,?,?,?)
            """, link.id(), link.characterId(), link.revisionNo(), link.assetId(), link.mediaType().name(),
            link.reading(), link.locale(), link.isDefault(), link.strokeVersion());
    }

    private UploadRow mapUpload(ResultSet row, int index) throws SQLException {
        StoredObject object = object(row, "declared_");
        String raw = row.getString("declaration");
        MediaDeclaration declaration = null;
        if (raw != null) {
            try {
                JsonNode node = json.readTree(raw);
                declaration = new MediaDeclaration(object, MediaDeclaration.SourceType.valueOf(node.get("sourceType").asText()),
                    node.get("provider").asText(), node.get("sourceReference").asText(),
                    node.get("licenseReference").asText(), node.get("provenance").toString());
            } catch (JsonProcessingException | RuntimeException invalid) {
                throw new SQLException("Invalid persisted upload declaration", invalid);
            }
        }
        return new UploadRow(uuid(row,"id"), uuid(row,"created_by"), uuid(row,"idempotency_key"), object,
            declaration, MediaUploadStatus.valueOf(row.getString("status")), instant(row,"created_at"),
            instant(row,"expires_at"), instant(row,"uploaded_at"), instant(row,"terminal_at"),
            uuid(row,"asset_id"), row.getString("failure_code"));
    }

    private AssetRow mapAsset(ResultSet row, int index) throws SQLException {
        StoredObject stored = object(row, "");
        var object = new ObjectRow(uuid(row,"object_id"), stored, instant(row,"object_created_at"));
        var declaration = new MediaDeclaration(stored, MediaDeclaration.SourceType.valueOf(row.getString("source_type")),
            row.getString("provider"), row.getString("source_reference"), row.getString("license_reference"),
            row.getString("provenance"));
        var state = new MediaAssetState(MediaAssetState.Status.valueOf(row.getString("status")),
            MediaAssetState.Review.valueOf(row.getString("review_status")),
            MediaAssetState.Rights.valueOf(row.getString("rights_status")));
        return new AssetRow(uuid(row,"id"), object, declaration, state, row.getLong("row_version"),
            uuid(row,"created_by"), instant(row,"created_at"), uuid(row,"reviewed_by"), instant(row,"reviewed_at"),
            row.getString("review_reason"), uuid(row,"rights_by"), instant(row,"rights_at"), row.getString("rights_reason"),
            uuid(row,"archived_by"), instant(row,"archived_at"));
    }

    private static StoredObject object(ResultSet row, String prefix) throws SQLException {
        return new StoredObject(new StorageKey(MediaFormat.valueOf(row.getString(prefix + "format")),
            row.getString(prefix + "sha256")), row.getLong(prefix + "size_bytes"));
    }

    private String declarationJson(MediaDeclaration declaration) {
        return json.createObjectNode()
            .put("sourceType", declaration.sourceType().name())
            .put("provider", declaration.provider())
            .put("sourceReference", declaration.sourceReference())
            .put("licenseReference", declaration.licenseReference())
            .set("provenance", provenance(declaration)).toString();
    }

    private JsonNode provenance(MediaDeclaration declaration) {
        try {
            JsonNode node = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readTree(declaration.provenanceJson());
            com.laoban.media.infrastructure.validation.ProvenanceJson.validate(node);
            // PostgreSQL is the authority for its canonical textual byte length.
            try {
                Integer bytes = jdbc.queryForObject("SELECT octet_length(CAST(? AS jsonb)::text)", Integer.class, node.toString());
                if (bytes == null || bytes > com.laoban.media.infrastructure.validation.ProvenanceJson.MAX_BYTES) {
                    throw new IllegalArgumentException("Provenance exceeds size limit");
                }
            } catch (org.springframework.dao.DataIntegrityViolationException invalid) {
                throw new IllegalArgumentException("Invalid JSONB provenance", invalid);
            }
            return node;
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException("Invalid provenance JSON", invalid);
        }
    }

    private static UUID uuid(ResultSet row, String name) throws SQLException {
        return row.getObject(name, UUID.class);
    }

    private static Instant instant(ResultSet row, String name) throws SQLException {
        var value = row.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }

    private static void checkPage(int page, int size) {
        if (page < 0 || page > 10000 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid pagination");
        }
    }
}
