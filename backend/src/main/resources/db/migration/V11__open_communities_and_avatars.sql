-- Las comunidades existentes siguen siendo cerradas: solo se abren las que su creador marque.
ALTER TABLE replica.community ADD COLUMN open_join boolean NOT NULL DEFAULT false;
-- Seis índices de catálogo: cabello-expresión-boca-color-iris-departamento. El dibujo vive en el cliente.
ALTER TABLE replica.account_profile ADD COLUMN avatar text CHECK (avatar ~ '^[0-9](-[0-9]){5}$');

CREATE FUNCTION replica.create_community(p_actor uuid,p_name text,p_description text,p_rules text,p_open boolean) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE new_id uuid:=gen_random_uuid();
BEGIN
 PERFORM 1 FROM replica.access_account WHERE id=p_actor AND enabled FOR SHARE;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1401',MESSAGE='session_required'; END IF;
 INSERT INTO replica.community(id,slug,name,description,rules,open_join)
 VALUES(new_id,'c-'||new_id,btrim(p_name),btrim(p_description),btrim(p_rules),p_open);
 INSERT INTO replica.community_membership(community_id,account_id,role) VALUES(new_id,p_actor,'ADMIN');
 RETURN new_id;
END $$;

-- Solo muestra las que el usuario puede aceptar: quien fue retirado o suspendido no la vuelve a ver.
-- shortcut: máximo 50 resultados, añadir búsqueda y páginas cuando haya más comunidades abiertas.
CREATE FUNCTION replica.open_communities(p_actor uuid)
RETURNS TABLE(id uuid,name text,description text,rules text,members bigint)
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM 1 FROM replica.access_account a WHERE a.id=p_actor AND a.enabled FOR SHARE;
 IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1401',MESSAGE='session_required'; END IF;
 RETURN QUERY SELECT c.id,c.name,c.description,c.rules,
 (SELECT count(*) FROM replica.community_membership m WHERE m.community_id=c.id AND m.active)
 FROM replica.community c WHERE c.active AND c.open_join
 AND NOT EXISTS(SELECT 1 FROM replica.community_membership m WHERE m.community_id=c.id AND m.account_id=p_actor)
 ORDER BY c.created_at DESC,c.id LIMIT 50;
END $$;

CREATE FUNCTION replica.join_community(p_actor uuid,p_community uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 INSERT INTO replica.community_membership(community_id,account_id)
 SELECT c.id,a.id FROM replica.community c,replica.access_account a
 WHERE c.id=p_community AND c.active AND c.open_join AND a.id=p_actor AND a.enabled
 ON CONFLICT DO NOTHING;
 -- Rechaza comunidades cerradas y también a retirados o suspendidos, cuya fila no cambia.
 PERFORM replica.require_community_member(p_actor,p_community);
END $$;

CREATE FUNCTION replica.set_avatar(p_actor uuid,p_avatar text) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.visible_profile(p_actor,p_actor);
 IF p_avatar IS NULL THEN RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='invalid_avatar'; END IF;
 UPDATE replica.account_profile SET avatar=p_avatar WHERE account_id=p_actor;
END $$;
CREATE FUNCTION replica.account_avatar(p_account uuid) RETURNS text
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
 SELECT avatar FROM replica.account_profile WHERE account_id=p_account
$$;

-- Igual que en V9, con el avatar añadido.
CREATE OR REPLACE FUNCTION replica.visible_profile(p_actor uuid,p_target uuid) RETURNS jsonb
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
 'declaredUniversity',declared_university,'declaredCareer',declared_career,'institutionalIdentityVerified',false,'avatar',avatar)
 FROM replica.account_profile WHERE account_id=p_target);
END $$;

REVOKE ALL ON FUNCTION replica.create_community(uuid,text,text,text,boolean),replica.open_communities(uuid),
 replica.join_community(uuid,uuid),replica.set_avatar(uuid,text),replica.account_avatar(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION replica.create_community(uuid,text,text,text,boolean),replica.open_communities(uuid),
 replica.join_community(uuid,uuid),replica.set_avatar(uuid,text),replica.account_avatar(uuid) TO "${backendLogin}";
