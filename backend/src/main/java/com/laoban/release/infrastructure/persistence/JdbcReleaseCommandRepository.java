package com.laoban.release.infrastructure.persistence;

import static com.laoban.release.infrastructure.persistence.ReleaseMembershipSql.MEMBERS;

import com.laoban.release.application.port.out.ReleaseCommandRepository;
import com.laoban.release.domain.ReleaseCommands.AdminRelease;
import com.laoban.release.domain.ReleaseCommands.Decision;
import com.laoban.release.domain.ReleaseCommands.Page;
import com.laoban.release.domain.ReleaseCommands.TextRights;
import com.laoban.release.domain.ReleaseException;
import com.laoban.release.domain.ReleaseValidation.Counts;
import com.laoban.release.domain.ReleaseValidation.Draft;
import com.laoban.release.domain.ReleaseValidation.Report;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcReleaseCommandRepository implements ReleaseCommandRepository {
    private final JdbcTemplate jdbc;

    public JdbcReleaseCommandRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static UUID id(ResultSet row, String field) throws SQLException {
        return row.getObject(field, UUID.class);
    }

    @Override
    public boolean lockLevel(UUID level) {
        // Serialize same-level commands. Curriculum archive cannot race this shared lock.
        if (jdbc.query(
                        "SELECT c.id FROM curriculums c JOIN levels l ON l.curriculum_id=c.id WHERE"
                                + " l.id=? FOR SHARE OF c",
                        (r, i) -> id(r, "id"),
                        level)
                .isEmpty()) return false;
        return !jdbc.query(
                        "SELECT id FROM levels WHERE id=? FOR UPDATE", (r, i) -> id(r, "id"), level)
                .isEmpty();
    }

    @Override
    public boolean lockRelease(UUID level, UUID release) {
        return !jdbc.query(
                        "SELECT id FROM catalog_releases WHERE level_id=? AND id=? FOR UPDATE",
                        (r, i) -> id(r, "id"),
                        level,
                        release)
                .isEmpty();
    }

    @Override
    public Optional<UUID> active(UUID level) {
        return jdbc
                .query(
                        "SELECT id FROM catalog_releases WHERE level_id=? AND status='PUBLISHED'",
                        (r, i) -> id(r, "id"),
                        level)
                .stream()
                .findFirst();
    }

    // Structural counts of managed releases are immutable; media eligibility is not.
    // Limit all aggregation to the selected page. Legacy/unsealed releases retain live
    // membership counts, including links pinned to word revisions.
    private static final String ADMIN_DETAILS =
            """
, unsealed_members AS MATERIALIZED (
    SELECT w.release_id,w.word_id,w.revision_no
    FROM selected r JOIN release_words w ON w.release_id=r.id
    LEFT JOIN catalog_release_seals s ON s.release_id=r.id AND s.kind='MANAGED'
    WHERE s.release_id IS NULL
), word_counts AS (
    SELECT release_id,count(*) AS words FROM unsealed_members GROUP BY release_id
), link_counts AS (
    SELECT w.release_id,count(DISTINCT l.character_id) AS characters,count(*) AS links
    FROM unsealed_members w JOIN word_character_links l USING(word_id,revision_no)
    GROUP BY w.release_id
), audio_counts AS (
    SELECT w.release_id,count(DISTINCT w.word_id) AS audio
    FROM selected r JOIN release_words w ON w.release_id=r.id
    JOIN word_revision_media m USING(word_id,revision_no)
    JOIN media_assets a ON a.id=m.asset_id
    WHERE m.media_type='AUDIO' AND m.is_default
        AND a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'
    GROUP BY w.release_id
), stroke_counts AS (
    SELECT w.release_id,count(DISTINCT l.character_id) AS strokes
    FROM selected r JOIN release_words w ON w.release_id=r.id
    JOIN word_character_links l USING(word_id,revision_no)
    JOIN character_revision_media m ON m.character_id=l.character_id AND m.revision_no=l.character_revision_no
    JOIN media_assets a ON a.id=m.asset_id
    WHERE m.media_type='STROKE_DATA'
        AND a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'
    GROUP BY w.release_id
), details AS (
    SELECT r.id,r.level_id,r.version,r.status,s.content_digest,s.sealed_at,
        CASE WHEN d.release_id IS NULL THEN 'LEGACY' ELSE 'MANAGED' END AS kind,
        CASE WHEN d.closed_at IS NULL THEN d.row_version END AS draft_version,
        coalesce(decision.status,'PENDING') AS rights,decision.id AS decision_id,
        coalesce(decision.offline_allowed,false) AS offline_allowed,
        coalesce(CASE WHEN s.kind='MANAGED' THEN s.word_count END,w.words,0) AS words,
        coalesce(CASE WHEN s.kind='MANAGED' THEN s.character_count END,l.characters,0) AS characters,
        coalesce(CASE WHEN s.kind='MANAGED' THEN s.link_count END,l.links,0) AS links,
        coalesce(a.audio,0) AS audio,coalesce(st.strokes,0) AS strokes
    FROM selected r
    LEFT JOIN content_level_drafts d ON d.release_id=r.id
    LEFT JOIN catalog_release_seals s ON s.release_id=r.id
    LEFT JOIN word_counts w ON w.release_id=r.id
    LEFT JOIN link_counts l ON l.release_id=r.id
    LEFT JOIN audio_counts a ON a.release_id=r.id
    LEFT JOIN stroke_counts st ON st.release_id=r.id
    LEFT JOIN LATERAL (
        SELECT x.id,x.status,x.offline_allowed FROM release_distribution_decisions x
        WHERE x.release_id=r.id AND x.content_digest=s.content_digest
        ORDER BY x.decision_sequence DESC LIMIT 1
    ) decision ON true
)
""";

    private static final String ADMIN_GET =
            """
WITH selected AS MATERIALIZED (
    SELECT * FROM catalog_releases WHERE id=?
)
"""
                    + ADMIN_DETAILS
                    + "SELECT * FROM details";

    // Paginate before evaluating counts/rights. The totals row preserves empty-page metadata.
    private static final String ADMIN_PAGE =
            """
WITH selected AS MATERIALIZED (
    SELECT * FROM catalog_releases WHERE level_id=? ORDER BY id LIMIT ? OFFSET ?
), totals AS (
    SELECT count(*) AS total FROM catalog_releases WHERE level_id=?
)
"""
                    + ADMIN_DETAILS
                    + """
SELECT totals.total,details.* FROM totals LEFT JOIN details ON true ORDER BY details.id
""";

    private AdminRelease admin(ResultSet r, int i) throws SQLException {
        var sealed = r.getTimestamp("sealed_at");
        return new AdminRelease(
                id(r, "id"),
                id(r, "level_id"),
                r.getString("version"),
                r.getString("status"),
                r.getString("kind"),
                r.getString("content_digest"),
                r.getObject("draft_version", Long.class),
                sealed == null ? null : sealed.toInstant(),
                new Counts(
                        r.getLong("words"),
                        r.getLong("characters"),
                        r.getLong("links"),
                        r.getLong("audio"),
                        r.getLong("strokes")),
                r.getString("rights"),
                id(r, "decision_id"),
                r.getBoolean("offline_allowed"));
    }

    @Override
    public Optional<AdminRelease> get(UUID release) {
        return jdbc
                .query(
                        ADMIN_GET,
                        this::admin,
                        release)
                .stream()
                .findFirst();
    }

    @Override
    public Page list(UUID level, int page, int size) {
        var rows =
                jdbc.query(
                        ADMIN_PAGE,
                        (r, i) ->
                                new AdminPageRow(
                                        id(r, "id") == null ? null : admin(r, i),
                                        r.getLong("total")),
                        level,
                        size,
                        (long) page * size,
                        level);
        long total = rows.getFirst().total();
        return new Page(
                rows.stream().map(AdminPageRow::release).filter(Objects::nonNull).toList(),
                page,
                size,
                total,
                (total + size - 1) / size);
    }

    private record AdminPageRow(AdminRelease release, long total) {}

    @Override
    public Optional<Draft> historic(UUID level, UUID release) {
        return jdbc
                .query(
                        """
SELECT d.release_id,d.level_id,d.row_version,s.target_vocabulary_count,r.version AS release_version,(l.archived OR c.archived) AS archived,
    (SELECT id FROM catalog_releases WHERE level_id=l.id AND status='PUBLISHED') AS active_id
FROM content_level_drafts d JOIN levels l ON l.id=d.level_id JOIN curriculums c ON c.id=l.curriculum_id
JOIN catalog_releases r ON r.id=d.release_id
JOIN published_level_snapshots s ON s.release_id=d.release_id
WHERE d.level_id=? AND d.release_id=? AND d.closed_at IS NOT NULL AND r.status='RETIRED'
""",
                        (r, i) ->
                                new Draft(
                                        id(r, "release_id"),
                                        id(r, "level_id"),
                                        r.getLong("row_version"),
                                        id(r, "active_id"),
                                        r.getObject("target_vocabulary_count", Integer.class),
                                        r.getBoolean("archived"),
                                        false,
                                        r.getString("release_version")),
                        level,
                        release)
                .stream()
                .findFirst();
    }

    @Override
    public void label(UUID release, String version) {
        try {
            if (jdbc.update(
                            "UPDATE catalog_releases SET version=? WHERE id=? AND status='DRAFT'",
                            version,
                            release)
                    != 1)
                throw new ReleaseException(ReleaseException.Kind.CONFLICT, "Draft changed");
        } catch (DuplicateKeyException e) {
            throw new ReleaseException(ReleaseException.Kind.CONFLICT, "Version already exists");
        }
        if (jdbc.update(
                        "UPDATE content_level_drafts SET row_version=row_version+1 WHERE"
                                + " release_id=? AND closed_at IS NULL",
                        release)
                != 1) throw new IllegalStateException("Draft version update failed");
    }

    @Override
    public void lockAssets(UUID release) {
        jdbc.query(
                MEMBERS
                        + " SELECT a.id FROM asset_ids x JOIN media_assets a ON a.id=x.asset_id"
                        + " ORDER BY a.id FOR UPDATE OF a",
                (r, i) -> id(r, "id"),
                release);
    }

    @Override
    public Decision appendRights(UUID actor, UUID release, TextRights request) {
        UUID decision = UUID.randomUUID();
        return jdbc.queryForObject(
                """
INSERT INTO release_distribution_decisions(id,release_id,content_digest,status,offline_allowed,evidence_reference,reason,actor_id)
VALUES (?,?,?,?,?,?,?,?) RETURNING id,release_id,content_digest,status,offline_allowed,decided_at
""",
                (r, i) ->
                        new Decision(
                                id(r, "id"),
                                id(r, "release_id"),
                                r.getString("content_digest"),
                                r.getString("status"),
                                r.getBoolean("offline_allowed"),
                                r.getTimestamp("decided_at").toInstant()),
                decision,
                release,
                request.contentDigest(),
                request.status(),
                request.offlineAllowed(),
                request.evidenceReference(),
                request.reason(),
                actor);
    }

    @Override
    public void seal(UUID actor, UUID release, Report report) {
        jdbc.update(
                """
INSERT INTO published_level_snapshots(release_id,level_id,curriculum_id,code,name,description,sort_order,target_vocabulary_count)
SELECT d.release_id,d.level_id,l.curriculum_id,l.code,d.name,d.description,d.sort_order,d.target_vocabulary_count
FROM content_level_drafts d JOIN levels l ON l.id=d.level_id WHERE d.release_id=?
""",
                release);
        jdbc.update(
                """
INSERT INTO published_topic_snapshots(release_id,level_id,topic_id,code,name,name_zh,description,sort_order)
SELECT release_id,level_id,topic_id,code,name,name_zh,description,sort_order FROM content_topic_drafts
WHERE release_id=? AND NOT archived
""",
                release);
        jdbc.update(
                """
INSERT INTO release_character_revisions(release_id,character_id,character_revision_no)
SELECT DISTINCT w.release_id,l.character_id,l.character_revision_no
FROM release_words w JOIN word_character_links l USING(word_id,revision_no) WHERE w.release_id=?
""",
                release);
        var counts = report.counts();
        jdbc.update(
                """
INSERT INTO catalog_release_seals(release_id,schema_version,content_digest,policy_version,kind,sealed_by,word_count,character_count,link_count)
VALUES (?,1,?,1,'MANAGED',?,?,?,?)
""",
                release,
                report.contentDigest(),
                actor,
                counts.words(),
                counts.characters(),
                counts.links());
        if (jdbc.update(
                        "UPDATE content_level_drafts SET closed_at=now() WHERE release_id=? AND"
                                + " closed_at IS NULL",
                        release)
                != 1) throw new IllegalStateException("Draft close failed");
    }

    @Override
    public void switchActive(UUID level, UUID prior, UUID target) {
        if (prior != null
                && jdbc.update(
                                "UPDATE catalog_releases SET status='RETIRED' WHERE id=? AND"
                                        + " level_id=? AND status='PUBLISHED'",
                                prior,
                                level)
                        != 1) throw new IllegalStateException("Active release changed");
        if (jdbc.update(
                        "UPDATE catalog_releases SET status='PUBLISHED' WHERE id=? AND level_id=?"
                                + " AND status IN ('DRAFT','RETIRED')",
                        target,
                        level)
                != 1) throw new IllegalStateException("Target release changed");
    }
}
