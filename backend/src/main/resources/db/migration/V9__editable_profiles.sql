ALTER TABLE replica.account_profile ADD COLUMN description text NOT NULL DEFAULT '' CHECK(char_length(description)<=300),
 ADD COLUMN version bigint NOT NULL DEFAULT 0;
CREATE FUNCTION replica.visible_profile(p_actor uuid,p_target uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM 1 FROM replica.access_account WHERE id=p_actor AND enabled FOR SHARE;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1401',MESSAGE='session_required'; END IF;
 IF NOT EXISTS(SELECT 1 FROM replica.access_account WHERE id=p_target AND enabled) OR
 (p_actor<>p_target AND NOT EXISTS(SELECT 1 FROM replica.community_membership own
 JOIN replica.community_membership target ON target.community_id=own.community_id
 JOIN replica.community c ON c.id=own.community_id
 WHERE own.account_id=p_actor AND target.account_id=p_target AND own.active AND target.active AND c.active)) THEN
 RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='profile_unavailable'; END IF;
 RETURN (SELECT jsonb_build_object('accountId',account_id,'alias',alias,'description',description,
 'declaredUniversity',declared_university,'declaredCareer',declared_career,'institutionalIdentityVerified',false)
 FROM replica.account_profile WHERE account_id=p_target);
END $$;
CREATE FUNCTION replica.editable_profile(p_actor uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 RETURN replica.visible_profile(p_actor,p_actor)||jsonb_build_object('version',(SELECT version FROM replica.account_profile WHERE account_id=p_actor));
END $$;
CREATE FUNCTION replica.update_profile(p_actor uuid,p_alias text,p_description text,p_university text,p_career text,p_version bigint) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.visible_profile(p_actor,p_actor);
 IF p_alias IS NULL OR char_length(btrim(p_alias)) NOT BETWEEN 2 AND 60 OR p_description IS NULL OR char_length(p_description)>300
 OR (p_university IS NOT NULL AND char_length(btrim(p_university)) NOT BETWEEN 1 AND 120)
 OR (p_career IS NOT NULL AND char_length(btrim(p_career)) NOT BETWEEN 1 AND 120) OR p_version IS NULL THEN
 RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_profile'; END IF;
 UPDATE replica.account_profile SET alias=btrim(p_alias),description=p_description,declared_university=p_university,
 declared_career=p_career,version=version+1 WHERE account_id=p_actor AND version=p_version;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1409',MESSAGE='stale_profile'; END IF;
 RETURN replica.editable_profile(p_actor);
END $$;
CREATE FUNCTION replica.profile_activity(p_actor uuid,p_target uuid,p_time timestamptz,p_id uuid,p_limit integer)
RETURNS TABLE(id uuid,kind text,community_id uuid,post_id uuid,title text,body text,created_at timestamptz)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.visible_profile(p_actor,p_target);
 IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 51 OR (p_time IS NULL)<>(p_id IS NULL) THEN
 RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_page'; END IF;
 RETURN QUERY WITH allowed AS (
 SELECT m.community_id FROM replica.community_membership m JOIN replica.community c ON c.id=m.community_id
 WHERE m.account_id=p_actor AND m.active AND c.active
 ), activity AS (
 SELECT p.id,'POST'::text kind,p.community_id,p.id post_id,p.title,p.body,p.created_at
 FROM replica.community_post p JOIN allowed a ON a.community_id=p.community_id WHERE p.author_account_id=p_target AND p.status='ACTIVE'
 UNION ALL
 SELECT comment.id,'COMMENT'::text,p.community_id,p.id,p.title,comment.body,comment.created_at
 FROM replica.community_comment comment JOIN replica.community_post p ON p.id=comment.post_id
 JOIN allowed a ON a.community_id=p.community_id
 WHERE comment.author_account_id=p_target AND comment.status='ACTIVE' AND p.status='ACTIVE'
 ) SELECT a.id,a.kind,a.community_id,a.post_id,a.title,a.body,a.created_at FROM activity a
 WHERE p_time IS NULL OR (a.created_at,a.id)<(p_time,p_id)
 ORDER BY a.created_at DESC,a.id DESC LIMIT p_limit;
END $$;
REVOKE ALL ON FUNCTION replica.visible_profile(uuid,uuid),replica.editable_profile(uuid),
 replica.update_profile(uuid,text,text,text,text,bigint),replica.profile_activity(uuid,uuid,timestamptz,uuid,integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION replica.visible_profile(uuid,uuid),replica.editable_profile(uuid),
 replica.update_profile(uuid,text,text,text,text,bigint),replica.profile_activity(uuid,uuid,timestamptz,uuid,integer) TO "${backendLogin}";
