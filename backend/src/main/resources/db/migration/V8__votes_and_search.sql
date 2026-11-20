CREATE TABLE replica.post_vote (
 post_id uuid NOT NULL REFERENCES replica.community_post(id) ON DELETE RESTRICT,
 account_id uuid NOT NULL REFERENCES replica.access_account(id) ON DELETE RESTRICT,
 value smallint NOT NULL CHECK(value IN (-1,1)),
 PRIMARY KEY(post_id,account_id)
);
CREATE INDEX vote_by_account ON replica.post_vote(account_id,post_id);
ALTER TABLE replica.post_vote ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON replica.post_vote FROM PUBLIC,replica_app,replica_academic;
CREATE FUNCTION replica.set_post_vote(p_actor uuid,p_community uuid,p_post uuid,p_value integer)
RETURNS TABLE(score bigint,my_vote integer)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 IF p_value IS NULL OR p_value NOT IN (-1,0,1) THEN RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_vote'; END IF;
 PERFORM 1 FROM replica.community_post p WHERE p.id=p_post AND p.community_id=p_community
   AND p.status='ACTIVE' AND p.author_account_id<>p_actor FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='post_unavailable'; END IF;
 IF p_value=0 THEN DELETE FROM replica.post_vote WHERE post_id=p_post AND account_id=p_actor;
 ELSE INSERT INTO replica.post_vote VALUES(p_post,p_actor,p_value)
   ON CONFLICT(post_id,account_id) DO UPDATE SET value=EXCLUDED.value; END IF;
 RETURN QUERY SELECT COALESCE(sum(v.value),0)::bigint,p_value FROM replica.post_vote v WHERE v.post_id=p_post;
END $$;

-- Literal case-insensitive substring search. Accents remain significant; no extensions.
-- Ranking is live: score changes between pages can move rows across the cursor.
CREATE FUNCTION replica.discover_posts(p_actor uuid,p_community uuid,p_time timestamptz,p_id uuid,p_limit integer,p_tag uuid,p_query text,p_order text,p_score bigint)
RETURNS TABLE(id uuid,community_id uuid,author_account_id uuid,author_alias text,title text,body text,created_at timestamptz,status text,comment_count bigint,score bigint,my_vote integer)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 51 OR p_query IS NULL OR char_length(p_query)>200
 OR p_order IS NULL OR p_order NOT IN ('recent','score') OR (p_time IS NULL)<>(p_id IS NULL)
 OR (p_order='score' AND (p_time IS NULL)<>(p_score IS NULL))
 OR (p_order='recent' AND p_score IS NOT NULL) THEN RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_page'; END IF;
 IF p_tag IS NOT NULL AND NOT EXISTS(SELECT 1 FROM replica.community_tag t WHERE t.id=p_tag AND t.community_id=p_community AND t.active) THEN
 RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='tag_unavailable'; END IF;
 RETURN QUERY WITH ranked AS (
 SELECT p.id,p.community_id,p.author_account_id,a.alias,
 CASE WHEN p.status='DELETED' THEN 'Publicación eliminada' ELSE p.title END AS title,
 CASE WHEN p.status='ACTIVE' THEN p.body ELSE NULL END AS body,p.created_at,p.status,
 (SELECT count(*) FROM replica.community_comment c WHERE c.post_id=p.id AND c.status='ACTIVE') AS comments,
 COALESCE(v.total,0)::bigint AS points,COALESCE(v.own,0)::integer AS own
 FROM replica.community_post p JOIN replica.account_profile a ON a.account_id=p.author_account_id
 LEFT JOIN (SELECT pv.post_id,sum(pv.value) total,max(pv.value) FILTER(WHERE pv.account_id=p_actor) own
 FROM replica.post_vote pv JOIN replica.community_post cp ON cp.id=pv.post_id WHERE cp.community_id=p_community GROUP BY pv.post_id) v ON v.post_id=p.id
 WHERE p.community_id=p_community AND p.status<>'HIDDEN'
 AND (p_query='' OR (p.status='ACTIVE' AND (strpos(lower(p.title),lower(p_query))>0 OR strpos(lower(p.body),lower(p_query))>0)))
 AND (p_tag IS NULL OR EXISTS(SELECT 1 FROM replica.community_post_tag pt WHERE pt.post_id=p.id AND pt.community_id=p_community AND pt.tag_id=p_tag))
 ) SELECT r.id,r.community_id,r.author_account_id,r.alias,r.title,r.body,r.created_at,r.status,r.comments,r.points,r.own
 FROM ranked r WHERE p_time IS NULL OR
 (p_order='recent' AND (r.created_at,r.id)<(p_time,p_id)) OR
 (p_order='score' AND (r.points,r.created_at,r.id)<(p_score,p_time,p_id))
 ORDER BY CASE WHEN p_order='score' THEN r.points END DESC,r.created_at DESC,r.id DESC LIMIT p_limit;
END $$;
REVOKE ALL ON FUNCTION replica.set_post_vote(uuid,uuid,uuid,integer),replica.discover_posts(uuid,uuid,timestamptz,uuid,integer,uuid,text,text,bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION replica.set_post_vote(uuid,uuid,uuid,integer),replica.discover_posts(uuid,uuid,timestamptz,uuid,integer,uuid,text,text,bigint) TO "${backendLogin}";
