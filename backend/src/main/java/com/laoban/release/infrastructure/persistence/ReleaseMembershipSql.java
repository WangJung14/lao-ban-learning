package com.laoban.release.infrastructure.persistence;

/** Shared revision-pinned membership projection used for validation and locking. */
final class ReleaseMembershipSql {
    private ReleaseMembershipSql() {}

    static final String MEMBERS =
            """
            WITH rw AS (SELECT word_id,revision_no FROM release_words WHERE release_id=?),
            links AS (SELECT w.* FROM word_character_links w JOIN rw USING(word_id,revision_no)),
            cr AS (SELECT DISTINCT character_id,character_revision_no FROM links),
            wm AS (SELECT m.* FROM word_revision_media m JOIN rw USING(word_id,revision_no)),
            cm AS (SELECT m.* FROM character_revision_media m JOIN cr
                ON cr.character_id=m.character_id AND cr.character_revision_no=m.revision_no),
            asset_ids AS (SELECT asset_id FROM wm UNION SELECT asset_id FROM cm)
            """;

}
