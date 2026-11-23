-- Keep the legacy list function intact; expose a permission-first keyset queue.
CREATE INDEX report_queue_by_status ON replica.community_report(community_id,status,created_at DESC,id DESC);
ALTER TABLE replica.community_report ADD COLUMN resolution_action text
 CHECK(resolution_action IN ('RESOLUTION','HIDE'));
UPDATE replica.community_report r SET resolution_action=CASE WHEN EXISTS(
 SELECT 1 FROM replica.community_moderation_event e WHERE e.report_id=r.id AND e.action IN ('HIDE_POST','HIDE_COMMENT'))
 THEN 'HIDE' ELSE 'RESOLUTION' END WHERE r.status<>'OPEN';
ALTER TABLE replica.community_report ADD CONSTRAINT report_resolution_action_state
 CHECK((status='OPEN' AND resolution_action IS NULL) OR (status<>'OPEN' AND resolution_action IS NOT NULL));

CREATE FUNCTION replica.require_community_moderator(p_actor uuid,p_community uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 IF NOT EXISTS(SELECT 1 FROM replica.community_membership m WHERE m.community_id=p_community
   AND m.account_id=p_actor AND m.active AND m.role IN ('MODERATOR','ADMIN')) THEN
   RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='community_unavailable';
 END IF;
END $$;

CREATE FUNCTION replica.moderation_reports_page(p_actor uuid,p_community uuid,p_status text,
 p_before_time timestamptz,p_before_id uuid,p_limit integer)
RETURNS TABLE(id uuid,post_id uuid,comment_id uuid,reason text,reporter_alias text,created_at timestamptz,
 content_author_alias text,content text,content_status text,status text)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_moderator(p_actor,p_community);
 IF p_status IS NULL OR p_status NOT IN ('OPEN','RESOLVED','DISMISSED') OR p_limit IS NULL
   OR p_limit NOT BETWEEN 1 AND 50 OR (p_before_time IS NULL)<>(p_before_id IS NULL) THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_page';
 END IF;
 RETURN QUERY SELECT r.id,r.post_id,r.comment_id,r.reason,reporter.alias,r.created_at,
   CASE WHEN r.post_id IS NOT NULL THEN pa.alias ELSE ca.alias END,
   CASE WHEN r.post_id IS NOT NULL AND p.status='ACTIVE' THEN p.body
        WHEN r.comment_id IS NOT NULL AND c.status='ACTIVE' AND parent.status='ACTIVE' THEN c.body ELSE NULL END,
   CASE WHEN r.post_id IS NOT NULL THEN p.status ELSE c.status END,r.status
 FROM replica.community_report r JOIN replica.account_profile reporter ON reporter.account_id=r.reporter_account_id
 LEFT JOIN replica.community_post p ON p.id=r.post_id LEFT JOIN replica.account_profile pa ON pa.account_id=p.author_account_id
 LEFT JOIN replica.community_comment c ON c.id=r.comment_id LEFT JOIN replica.account_profile ca ON ca.account_id=c.author_account_id
 LEFT JOIN replica.community_post parent ON parent.id=c.post_id
 WHERE r.community_id=p_community AND r.status=p_status
   AND (p_before_time IS NULL OR (r.created_at,r.id)<(p_before_time,p_before_id))
 ORDER BY r.created_at DESC,r.id DESC LIMIT p_limit+1;
END $$;

-- One report lock serializes both endpoints. Terminal results never mutate again.
CREATE FUNCTION replica.finish_community_report(p_actor uuid,p_community uuid,p_report uuid,
 p_resolution text,p_note text,p_hide boolean) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE saved replica.community_report%ROWTYPE; affected integer; hide_action text;
BEGIN
 PERFORM replica.require_community_moderator(p_actor,p_community);
 IF p_resolution IS NULL OR p_resolution NOT IN ('RESOLVED','DISMISSED') OR p_note IS NULL
   OR char_length(btrim(p_note)) NOT BETWEEN 3 AND 1000 THEN
   RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_resolution';
 END IF;
 SELECT * INTO saved FROM replica.community_report r WHERE r.id=p_report AND r.community_id=p_community FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1404',MESSAGE='report_unavailable'; END IF;
 IF saved.status<>'OPEN' THEN
   IF saved.status=p_resolution AND saved.resolved_by=p_actor AND saved.resolution_note=btrim(p_note)
     AND saved.resolution_action=(CASE WHEN p_hide THEN 'HIDE' ELSE 'RESOLUTION' END) THEN RETURN; END IF;
   RAISE EXCEPTION USING ERRCODE='P1409',MESSAGE='report_resolution_conflict';
 END IF;
 IF p_hide THEN
   IF saved.post_id IS NOT NULL THEN
     UPDATE replica.community_post SET status='HIDDEN'
       WHERE id=saved.post_id AND community_id=p_community AND status='ACTIVE';
     hide_action:='HIDE_POST';
   ELSE
     -- Lock the parent before its comment so deletion/hiding and moderation agree.
     PERFORM 1 FROM replica.community_post p JOIN replica.community_comment c ON c.post_id=p.id
       WHERE c.id=saved.comment_id AND p.community_id=p_community FOR SHARE OF p;
     UPDATE replica.community_comment c SET status='HIDDEN',updated_at=clock_timestamp()
       FROM replica.community_post p WHERE c.id=saved.comment_id AND p.id=c.post_id
         AND p.community_id=p_community AND c.status='ACTIVE' AND p.status='ACTIVE';
     hide_action:='HIDE_COMMENT';
   END IF;
   GET DIAGNOSTICS affected=ROW_COUNT;
   IF affected>0 THEN
     INSERT INTO replica.community_moderation_event(community_id,actor_account_id,post_id,comment_id,report_id,action,reason)
       VALUES(p_community,p_actor,saved.post_id,saved.comment_id,p_report,hide_action,btrim(p_note));
   END IF;
 END IF;
 UPDATE replica.community_report SET status=p_resolution,resolved_at=clock_timestamp(),
   resolved_by=p_actor,resolution_note=btrim(p_note),resolution_action=CASE WHEN p_hide THEN 'HIDE' ELSE 'RESOLUTION' END WHERE id=p_report;
 INSERT INTO replica.community_moderation_event(community_id,actor_account_id,post_id,comment_id,report_id,action,reason)
   VALUES(p_community,p_actor,saved.post_id,saved.comment_id,p_report,
     CASE p_resolution WHEN 'RESOLVED' THEN 'RESOLVE_REPORT' ELSE 'DISMISS_REPORT' END,btrim(p_note));
END $$;

CREATE OR REPLACE FUNCTION replica.resolve_community_report(p_actor uuid,p_community uuid,p_report uuid,p_resolution text,p_note text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN PERFORM replica.finish_community_report(p_actor,p_community,p_report,p_resolution,p_note,false); END $$;

CREATE OR REPLACE FUNCTION replica.hide_reported_content(p_actor uuid,p_community uuid,p_report uuid,p_note text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN PERFORM replica.finish_community_report(p_actor,p_community,p_report,'RESOLVED',p_note,true); END $$;

REVOKE ALL ON FUNCTION replica.require_community_moderator(uuid,uuid),
 replica.finish_community_report(uuid,uuid,uuid,text,text,boolean),
 replica.moderation_reports_page(uuid,uuid,text,timestamptz,uuid,integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION replica.moderation_reports_page(uuid,uuid,text,timestamptz,uuid,integer) TO "${backendLogin}";
