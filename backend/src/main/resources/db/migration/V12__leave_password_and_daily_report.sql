-- Salir borra la membresía propia: quien sale puede volver; retirados y suspendidos conservan su fila y siguen fuera.
CREATE FUNCTION replica.leave_community(p_actor uuid,p_community uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 -- Mismo orden de bloqueo que require_community_admin: dos administradores no pueden salir a la vez.
 PERFORM 1 FROM replica.community WHERE id=p_community FOR UPDATE;
 PERFORM replica.require_community_member(p_actor,p_community);
 DELETE FROM replica.community_membership WHERE community_id=p_community AND account_id=p_actor;
 IF NOT EXISTS(SELECT 1 FROM replica.community_membership WHERE community_id=p_community AND active) THEN
   -- Nadie queda dentro: se archiva, sin borrar publicaciones.
   UPDATE replica.community SET active=false WHERE id=p_community;
 ELSIF NOT EXISTS(SELECT 1 FROM replica.community_membership m JOIN replica.access_account a ON a.id=m.account_id
   WHERE m.community_id=p_community AND m.role='ADMIN' AND m.active AND a.enabled) THEN
   RAISE EXCEPTION USING ERRCODE='P1409',MESSAGE='last_administrator'; END IF;
END $$;

CREATE FUNCTION replica.set_community_open(p_actor uuid,p_community uuid,p_open boolean) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_admin(p_actor,p_community);
 UPDATE replica.community SET open_join=p_open WHERE id=p_community;
END $$;

-- Igual que en V7, con open_join añadido.
CREATE OR REPLACE FUNCTION replica.community_administration(p_actor uuid,p_community uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 PERFORM replica.require_community_admin(p_actor,p_community);
 RETURN jsonb_build_object(
 'community',(SELECT jsonb_build_object('id',id,'name',name,'description',description,'rules',rules,'version',version,'open',open_join)
   FROM replica.community WHERE id=p_community),
 'members',COALESCE((SELECT jsonb_agg(jsonb_build_object('accountId',m.account_id,'alias',p.alias,'role',m.role,'state',m.state) ORDER BY p.alias,m.account_id)
   FROM replica.community_membership m JOIN replica.account_profile p ON p.account_id=m.account_id WHERE m.community_id=p_community),'[]'::jsonb),
 'tags',COALESCE((SELECT jsonb_agg(jsonb_build_object('id',id,'name',name,'active',active) ORDER BY name,id)
   FROM replica.community_tag WHERE community_id=p_community),'[]'::jsonb),
 'offeringId',(SELECT offering_id FROM replica.community_academic_link WHERE community_id=p_community));
END $$;

-- El backend comprueba la contraseña actual; exigir el hash leído evita pisar un cambio simultáneo.
CREATE FUNCTION replica.change_password(p_actor uuid,p_current_hash text,p_new_hash text) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
BEGIN
 UPDATE replica.access_account SET password_hash=p_new_hash WHERE id=p_actor AND enabled AND password_hash=p_current_hash;
 RETURN FOUND;
END $$;

-- Informe de solo lectura. La energía se calcula por comunidad: un total global revelaría actividad en grupos privados.
-- "Hoy" sigue la zona horaria de la sesión, que el controlador JDBC toma del servidor.
CREATE FUNCTION replica.community_report(p_actor uuid,p_community uuid) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,pg_temp AS $$
DECLARE today timestamptz:=date_trunc('day',now()); produced bigint; staff bigint; ranking jsonb;
BEGIN
 PERFORM replica.require_community_member(p_actor,p_community);
 SELECT (SELECT count(*) FROM replica.community_post WHERE community_id=p_community AND status='ACTIVE' AND created_at>=today)
  +(SELECT count(*) FROM replica.community_comment c JOIN replica.community_post p ON p.id=c.post_id
    WHERE p.community_id=p_community AND p.status='ACTIVE' AND c.status='ACTIVE' AND c.created_at>=today) INTO produced;
 SELECT count(*) INTO staff FROM replica.community_membership WHERE community_id=p_community AND active;
 WITH scored AS (
  SELECT m.account_id,f.alias,f.avatar,GREATEST(COALESCE((SELECT sum(v.value) FROM replica.post_vote v
    JOIN replica.community_post p ON p.id=v.post_id
    WHERE p.community_id=p_community AND p.author_account_id=m.account_id AND p.status='ACTIVE'),0),0) energy
  FROM replica.community_membership m JOIN replica.account_profile f ON f.account_id=m.account_id
  WHERE m.community_id=p_community AND m.active
 ), ranked AS (SELECT *,row_number() OVER(ORDER BY energy DESC,alias,account_id) place FROM scored)
 SELECT jsonb_agg(jsonb_build_object('place',place,'accountId',account_id,'alias',alias,'avatar',avatar,'energy',energy) ORDER BY place)
 INTO ranking FROM ranked WHERE place<=10 OR account_id=p_actor;
 RETURN jsonb_build_object('produced',produced,'quota',GREATEST(5,staff),'staff',staff,'ranking',ranking);
END $$;

REVOKE ALL ON FUNCTION replica.leave_community(uuid,uuid),replica.set_community_open(uuid,uuid,boolean),
 replica.change_password(uuid,text,text),replica.community_report(uuid,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION replica.leave_community(uuid,uuid),replica.set_community_open(uuid,uuid,boolean),
 replica.change_password(uuid,text,text),replica.community_report(uuid,uuid) TO "${backendLogin}";
