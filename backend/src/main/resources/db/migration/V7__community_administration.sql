ALTER TABLE replica.community_membership ADD COLUMN state text NOT NULL DEFAULT 'ACTIVE'
    CHECK (state IN ('ACTIVE','REMOVED','SUSPENDED'));
UPDATE replica.community_membership SET state='REMOVED' WHERE NOT active;
-- Preserve compatibility with existing administrative scripts that use active.
CREATE FUNCTION replica.membership_state_sync() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 IF TG_OP='UPDATE' AND NEW.state IS DISTINCT FROM OLD.state THEN NEW.active := NEW.state='ACTIVE';
 ELSIF TG_OP='UPDATE' AND NEW.active IS DISTINCT FROM OLD.active THEN
   NEW.state := CASE WHEN NEW.active THEN 'ACTIVE' ELSE 'REMOVED' END;
 ELSIF TG_OP='INSERT' THEN
   IF NOT NEW.active AND NEW.state='ACTIVE' THEN NEW.state:='REMOVED'; END IF;
   NEW.active := NEW.state='ACTIVE';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER membership_state_sync BEFORE INSERT OR UPDATE ON replica.community_membership
 FOR EACH ROW EXECUTE FUNCTION replica.membership_state_sync();
REVOKE ALL ON FUNCTION replica.membership_state_sync() FROM PUBLIC;

ALTER TABLE replica.community ADD COLUMN version bigint NOT NULL DEFAULT 0;
CREATE TABLE replica.community_tag (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 community_id uuid NOT NULL REFERENCES replica.community(id) ON DELETE RESTRICT,
 name text NOT NULL CHECK(char_length(btrim(name)) BETWEEN 1 AND 40),
 active boolean NOT NULL DEFAULT true,
 UNIQUE(community_id,id)
);
CREATE UNIQUE INDEX tag_name_per_community ON replica.community_tag(community_id,lower(btrim(name)));
ALTER TABLE replica.community_post ADD CONSTRAINT post_community_identity UNIQUE(community_id,id);
CREATE TABLE replica.community_post_tag (
 community_id uuid NOT NULL,
 post_id uuid NOT NULL,
 tag_id uuid NOT NULL,
 PRIMARY KEY(community_id,post_id,tag_id),
 FOREIGN KEY(community_id,post_id) REFERENCES replica.community_post(community_id,id) ON DELETE RESTRICT,
 FOREIGN KEY(community_id,tag_id) REFERENCES replica.community_tag(community_id,id) ON DELETE RESTRICT
);
CREATE INDEX posts_by_tag ON replica.community_post_tag(community_id,tag_id,post_id);
ALTER TABLE replica.community_post ADD COLUMN creation_tags uuid[];
-- Reuse the existing semester/group offering, never derive identity from a name.
-- Optional team-managed metadata: does not create enrollments or memberships.
CREATE TABLE replica.community_academic_link (
 community_id uuid PRIMARY KEY REFERENCES replica.community(id) ON DELETE RESTRICT,
 offering_id uuid NOT NULL REFERENCES replica.offering(id) ON DELETE RESTRICT
);
ALTER TABLE replica.community_tag ENABLE ROW LEVEL SECURITY;
ALTER TABLE replica.community_post_tag ENABLE ROW LEVEL SECURITY;
ALTER TABLE replica.community_academic_link ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON replica.community_tag,replica.community_post_tag,replica.community_academic_link
 FROM PUBLIC,replica_app,replica_academic;

CREATE FUNCTION replica.require_community_admin(p_actor uuid,p_community uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 -- Acquire exclusive community lock BEFORE taking membership locks. All admin
 -- operations use this order; a pair of concurrent demotions cannot remove all admins.
 PERFORM 1 FROM replica.community WHERE id=p_community FOR UPDATE;
 PERFORM replica.require_community_member(p_actor,p_community);
 IF NOT EXISTS(SELECT 1 FROM replica.community_membership WHERE community_id=p_community
   AND account_id=p_actor AND active AND role='ADMIN') THEN
   RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='community_unavailable';
 END IF;
END $$;
REVOKE ALL ON FUNCTION replica.require_community_admin(uuid,uuid) FROM PUBLIC;

CREATE FUNCTION replica.community_administration(p_actor uuid,p_community uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_admin(p_actor,p_community);
 RETURN jsonb_build_object(
 'community',(SELECT jsonb_build_object('id',id,'name',name,'description',description,'rules',rules,'version',version)
   FROM replica.community WHERE id=p_community),
 'members',COALESCE((SELECT jsonb_agg(jsonb_build_object('accountId',m.account_id,'alias',p.alias,'role',m.role,'state',m.state) ORDER BY p.alias,m.account_id)
   FROM replica.community_membership m JOIN replica.account_profile p ON p.account_id=m.account_id WHERE m.community_id=p_community),'[]'::jsonb),
 'tags',COALESCE((SELECT jsonb_agg(jsonb_build_object('id',id,'name',name,'active',active) ORDER BY name,id)
   FROM replica.community_tag WHERE community_id=p_community),'[]'::jsonb),
 'offeringId',(SELECT offering_id FROM replica.community_academic_link WHERE community_id=p_community));
END $$;

CREATE FUNCTION replica.update_community(p_actor uuid,p_community uuid,p_name text,p_description text,p_rules text,p_version bigint,p_offering uuid)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_admin(p_actor,p_community);
 IF p_name IS NULL OR p_description IS NULL OR p_rules IS NULL OR p_version IS NULL
   OR char_length(btrim(p_name)) NOT BETWEEN 3 AND 100 OR char_length(p_description)>1000
   OR char_length(btrim(p_rules)) NOT BETWEEN 1 AND 3000 THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_community'; END IF;
 UPDATE replica.community SET name=btrim(p_name),description=p_description,rules=btrim(p_rules),version=version+1
 WHERE id=p_community AND version=p_version;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1409',MESSAGE='stale_community'; END IF;
 IF p_offering IS NULL THEN DELETE FROM replica.community_academic_link WHERE community_id=p_community;
 ELSE
   IF NOT EXISTS(SELECT 1 FROM replica.offering WHERE id=p_offering) THEN
     RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_offering'; END IF;
   INSERT INTO replica.community_academic_link VALUES(p_community,p_offering)
     ON CONFLICT(community_id) DO UPDATE SET offering_id=EXCLUDED.offering_id;
 END IF;
END $$;

CREATE FUNCTION replica.set_community_member(p_actor uuid,p_community uuid,p_account uuid,p_login text,p_role text,p_state text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE target uuid; previous replica.community_membership%ROWTYPE;
BEGIN
 PERFORM replica.require_community_admin(p_actor,p_community);
 IF (p_account IS NULL)=(p_login IS NULL) OR p_role IS NULL OR p_state IS NULL
   OR p_role NOT IN ('MEMBER','MODERATOR','ADMIN') OR p_state NOT IN ('ACTIVE','REMOVED','SUSPENDED') THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_membership'; END IF;
 SELECT id INTO target FROM replica.access_account WHERE enabled
   AND ((p_account IS NOT NULL AND id=p_account) OR (p_login IS NOT NULL AND login_identifier=p_login));
 IF target IS NULL THEN RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='account_unavailable'; END IF;
 SELECT * INTO previous FROM replica.community_membership WHERE community_id=p_community AND account_id=target;
 IF previous.role='ADMIN' AND previous.active AND (p_role<>'ADMIN' OR p_state<>'ACTIVE')
   AND NOT EXISTS(SELECT 1 FROM replica.community_membership m JOIN replica.access_account a ON a.id=m.account_id
     WHERE m.community_id=p_community AND m.account_id<>target AND m.role='ADMIN' AND m.active AND a.enabled) THEN
   RAISE EXCEPTION USING ERRCODE='P1409',MESSAGE='last_administrator'; END IF;
 INSERT INTO replica.community_membership(community_id,account_id,role,state,active)
   VALUES(p_community,target,p_role,p_state,p_state='ACTIVE')
 ON CONFLICT(community_id,account_id) DO UPDATE SET role=EXCLUDED.role,state=EXCLUDED.state,active=EXCLUDED.active;
END $$;

CREATE FUNCTION replica.save_community_tag(p_actor uuid,p_community uuid,p_tag uuid,p_name text,p_active boolean)
RETURNS uuid LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE saved uuid;
BEGIN
 PERFORM replica.require_community_admin(p_actor,p_community);
 IF p_name IS NULL OR char_length(btrim(p_name)) NOT BETWEEN 1 AND 40 OR p_active IS NULL THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_tag'; END IF;
 IF p_tag IS NULL THEN
   INSERT INTO replica.community_tag(community_id,name,active) VALUES(p_community,btrim(p_name),p_active) RETURNING id INTO saved;
 ELSE
   UPDATE replica.community_tag SET name=btrim(p_name),active=p_active WHERE id=p_tag AND community_id=p_community RETURNING id INTO saved;
   IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='tag_unavailable'; END IF;
 END IF;
 RETURN saved;
EXCEPTION WHEN unique_violation THEN RAISE EXCEPTION USING ERRCODE='P1409',MESSAGE='tag_name_conflict';
END $$;

CREATE FUNCTION replica.community_tags(p_actor uuid,p_community uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 RETURN COALESCE((SELECT jsonb_agg(jsonb_build_object('id',id,'name',name,'active',active) ORDER BY name,id)
 FROM replica.community_tag WHERE community_id=p_community AND active),'[]'::jsonb);
END $$;

CREATE FUNCTION replica.assign_post_tags(p_actor uuid,p_community uuid,p_post uuid,p_tags uuid[]) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 PERFORM 1 FROM replica.community_post WHERE id=p_post AND community_id=p_community AND status='ACTIVE'
   AND author_account_id=p_actor FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='post_unavailable'; END IF;
 IF p_tags IS NULL OR cardinality(p_tags)>5 OR EXISTS(SELECT 1 FROM unnest(p_tags) t
   WHERE t IS NULL OR NOT EXISTS(SELECT 1 FROM replica.community_tag WHERE id=t AND community_id=p_community AND active)) THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_tags'; END IF;
 DELETE FROM replica.community_post_tag WHERE community_id=p_community AND post_id=p_post;
 INSERT INTO replica.community_post_tag SELECT DISTINCT p_community,p_post,t FROM unnest(p_tags) t;
END $$;

CREATE FUNCTION replica.community_context(p_actor uuid,p_community uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 RETURN (SELECT jsonb_build_object('subjectId',s.id,'subjectName',s.name,'offeringId',o.id,'termCode',o.term_code,'sectionCode',o.section_code)
   FROM replica.community_academic_link l JOIN replica.offering o ON o.id=l.offering_id
   JOIN replica.subject s ON s.id=o.subject_id WHERE l.community_id=p_community);
END $$;

CREATE FUNCTION replica.create_tagged_community_post(p_actor uuid,p_community uuid,p_key uuid,p_title text,p_body text,p_tags uuid[])
RETURNS TABLE(id uuid,community_id uuid,author_account_id uuid,author_alias text,title text,body text,created_at timestamptz)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE saved record; previous uuid[]; normalized uuid[];
BEGIN
 IF p_tags IS NULL OR cardinality(p_tags)>5 OR array_position(p_tags,NULL) IS NOT NULL THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_tags'; END IF;
 SELECT COALESCE(array_agg(t ORDER BY t),'{}'::uuid[]) INTO normalized FROM (SELECT DISTINCT unnest(p_tags) t) valueset;
 SELECT * INTO saved FROM replica.create_community_post(p_actor,p_community,p_key,p_title,p_body);
 SELECT p.creation_tags INTO previous FROM replica.community_post p WHERE p.id=saved.id AND p.status='ACTIVE' FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='post_unavailable'; END IF;
 IF previous IS NULL THEN
   PERFORM replica.assign_post_tags(p_actor,p_community,saved.id,normalized);
   UPDATE replica.community_post p SET creation_tags=normalized WHERE p.id=saved.id;
 ELSIF previous IS DISTINCT FROM normalized THEN
   RAISE EXCEPTION USING ERRCODE='P1409',MESSAGE='post_request_conflict';
 END IF;
 -- Retries do not overwrite tags subsequently edited by the author.
 RETURN QUERY SELECT saved.id,saved.community_id,saved.author_account_id,saved.author_alias,saved.title,saved.body,saved.created_at;
END $$;

CREATE FUNCTION replica.community_posts_filtered(p_actor uuid,p_community uuid,p_before_time timestamptz,p_before_id uuid,p_limit integer,p_tag uuid)
RETURNS TABLE(id uuid,community_id uuid,author_account_id uuid,author_alias text,title text,body text,created_at timestamptz,status text,comment_count bigint)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 51 OR (p_before_time IS NULL)<>(p_before_id IS NULL) THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_page'; END IF;
 IF p_tag IS NOT NULL AND NOT EXISTS(SELECT 1 FROM replica.community_tag t WHERE t.id=p_tag AND t.community_id=p_community AND t.active) THEN
   RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='tag_unavailable'; END IF;
 RETURN QUERY SELECT p.id,p.community_id,p.author_account_id,a.alias,
   CASE WHEN p.status='DELETED' THEN 'Publicación eliminada' ELSE p.title END,
   CASE WHEN p.status='ACTIVE' THEN p.body ELSE NULL END,p.created_at,p.status,
   (SELECT count(*) FROM replica.community_comment c WHERE c.post_id=p.id AND c.status='ACTIVE')
 FROM replica.community_post p JOIN replica.account_profile a ON a.account_id=p.author_account_id
 WHERE p.community_id=p_community AND p.status<>'HIDDEN'
 AND (p_before_time IS NULL OR (p.created_at,p.id)<(p_before_time,p_before_id))
 AND (p_tag IS NULL OR EXISTS(SELECT 1 FROM replica.community_post_tag pt WHERE pt.post_id=p.id AND pt.community_id=p_community AND pt.tag_id=p_tag))
 ORDER BY p.created_at DESC,p.id DESC LIMIT p_limit;
END $$;

REVOKE ALL ON FUNCTION replica.community_administration(uuid,uuid),replica.update_community(uuid,uuid,text,text,text,bigint,uuid),
 replica.set_community_member(uuid,uuid,uuid,text,text,text),replica.save_community_tag(uuid,uuid,uuid,text,boolean),
 replica.community_tags(uuid,uuid),replica.assign_post_tags(uuid,uuid,uuid,uuid[]),replica.community_context(uuid,uuid),
 replica.community_posts_filtered(uuid,uuid,timestamptz,uuid,integer,uuid),
 replica.create_tagged_community_post(uuid,uuid,uuid,text,text,uuid[]) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION replica.community_administration(uuid,uuid),replica.update_community(uuid,uuid,text,text,text,bigint,uuid),
 replica.set_community_member(uuid,uuid,uuid,text,text,text),replica.save_community_tag(uuid,uuid,uuid,text,boolean),
 replica.community_tags(uuid,uuid),replica.assign_post_tags(uuid,uuid,uuid,uuid[]),replica.community_context(uuid,uuid),
 replica.community_posts_filtered(uuid,uuid,timestamptz,uuid,integer,uuid),
 replica.create_tagged_community_post(uuid,uuid,uuid,text,text,uuid[]) TO "${backendLogin}";
