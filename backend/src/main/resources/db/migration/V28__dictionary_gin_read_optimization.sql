-- R07.03: immutable search projections are read-heavy, written in publication batches.
-- Keep the existing generated grams, index, projection markers and all sealed data.
-- Serialize index policy transition with projection writers; normal SELECTs remain allowed.
LOCK TABLE dictionary_search_keys IN SHARE ROW EXCLUSIVE MODE;
SELECT pg_catalog.gin_clean_pending_list('dictionary_search_grams_idx'::regclass);
ALTER INDEX dictionary_search_grams_idx SET (fastupdate = off);

-- All longest grams of a literal substring must exist in its containing value.
-- Short queries still use uni/bigrams; exact strpos/starts_with rechecks are mandatory.
-- Query-only function: never replace dictionary_search_grams used by stored keys.
CREATE FUNCTION dictionary_search_query_grams(value text) RETURNS text[]
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT coalesce(array_agg(DISTINCT substr(value, i, least(3, char_length(value)))), ARRAY[]::text[])
    FROM generate_series(1, char_length(value) - least(3, char_length(value)) + 1) AS positions(i)
    WHERE value <> ''
$$;
