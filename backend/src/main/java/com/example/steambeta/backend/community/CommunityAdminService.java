package com.example.steambeta.backend.community;

import com.example.steambeta.backend.auth.AccountService;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional
public class CommunityAdminService {
    public record Settings(String name,String description,String rules,Long version,UUID offeringId,Boolean open) {}
    public record Member(UUID accountId,String login,String role,String state) {}
    public record Tag(UUID id,String name,Boolean active) {}
    public record Tags(java.util.List<UUID> tagIds) {}
    private final JdbcTemplate jdbc;
    private final AccountService accounts;
    private final ObjectMapper json;
    public CommunityAdminService(JdbcTemplate jdbc,AccountService accounts,ObjectMapper json) {
        this.jdbc=jdbc;this.accounts=accounts;this.json=json;
    }
    private JsonNode read(String sql,UUID community) {
        String result=jdbc.queryForObject(sql,String.class,accounts.current().accountId(),community);
        return result==null?json.nullNode():json.readTree(result);
    }
    public JsonNode administration(UUID community) { return read("select replica.community_administration(?,?)",community); }
    public JsonNode tags(UUID community) { return read("select replica.community_tags(?,?)",community); }
    public JsonNode context(UUID community) { return read("select replica.community_context(?,?)",community); }
    public JsonNode report(UUID community) { return read("select replica.community_report(?,?)",community); }
    public void settings(UUID community,Settings value) {
        if(value==null)throw bad();
        jdbc.queryForObject("select replica.update_community(?,?,?,?,?,?,?)",Object.class,accounts.current().accountId(),
                community,value.name(),value.description(),value.rules(),value.version(),value.offeringId());
        // Un cliente anterior no envía "open": en ese caso se conserva el valor guardado.
        if(value.open()!=null)jdbc.queryForObject("select replica.set_community_open(?,?,?)",Object.class,
                accounts.current().accountId(),community,value.open());
    }
    public void member(UUID community,Member value) {
        if(value==null)throw bad();
        jdbc.queryForObject("select replica.set_community_member(?,?,?,?,?,?)",Object.class,accounts.current().accountId(),
                community,value.accountId(),value.login(),value.role(),value.state());
    }
    public UUID tag(UUID community,Tag value) {
        if(value==null)throw bad();
        return jdbc.queryForObject("select replica.save_community_tag(?,?,?,?,?)",UUID.class,accounts.current().accountId(),
                community,value.id(),value.name(),value.active());
    }
    public void assign(UUID community,UUID post,Tags value) {
        if(value==null||value.tagIds()==null||value.tagIds().size()>5||value.tagIds().stream().anyMatch(java.util.Objects::isNull))throw bad();
        // Use the transaction-bound JDBC connection; never interpolate an array literal.
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            var array=connection.createArrayOf("uuid",value.tagIds().toArray());
            try(var statement=connection.prepareStatement("select replica.assign_post_tags(?,?,?,?)")) {
                statement.setObject(1,accounts.current().accountId());statement.setObject(2,community);
                statement.setObject(3,post);statement.setArray(4,array);statement.execute();
            } finally {array.free();}
            return null;
        });
    }
    private static ResponseStatusException bad(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"invalid_request");}
}
