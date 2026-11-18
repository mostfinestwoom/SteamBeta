-- Move the post-application V5 correction into an incremental migration.
-- V5 is restored to the exact checksum already recorded locally (-689475352).
CREATE OR REPLACE FUNCTION replica.community_posts(
    p_actor uuid, p_community uuid, p_before_time timestamptz, p_before_id uuid, p_limit integer
)
RETURNS TABLE (
    id uuid, community_id uuid, author_account_id uuid, author_alias text,
    title text, body text, created_at timestamptz, status text, comment_count bigint
)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM replica.require_community_member(p_actor, p_community);
    IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 51
       OR (p_before_time IS NULL) <> (p_before_id IS NULL) THEN
        RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'invalid_page';
    END IF;
    RETURN QUERY
    SELECT p.id, p.community_id, p.author_account_id, a.alias,
           CASE WHEN p.status = 'DELETED' THEN 'Publicación eliminada' ELSE p.title END,
           CASE WHEN p.status = 'ACTIVE' THEN p.body ELSE NULL END,
           p.created_at, p.status,
           (SELECT count(*) FROM replica.community_comment c WHERE c.post_id = p.id AND c.status = 'ACTIVE')
    FROM replica.community_post p
    JOIN replica.account_profile a ON a.account_id = p.author_account_id
    WHERE p.community_id = p_community AND p.status <> 'HIDDEN'
      AND (p_before_time IS NULL OR (p.created_at, p.id) < (p_before_time, p_before_id))
    ORDER BY p.created_at DESC, p.id DESC LIMIT p_limit;
END;
$$;
