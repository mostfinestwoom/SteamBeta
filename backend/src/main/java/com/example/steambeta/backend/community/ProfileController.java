package com.example.steambeta.backend.community;

import com.example.steambeta.backend.auth.AccountService;
import java.util.*;
import java.time.Instant;
import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.*;

@RestController
@Transactional
public class ProfileController {
 public record Edit(String alias,String description,String declaredUniversity,String declaredCareer,Long version){}
 public record Activity(UUID id,String kind,UUID communityId,UUID postId,String title,String body,Instant createdAt){}
 public record Page(List<Activity> items,Instant nextBeforeTime,UUID nextBeforeId){}
 private final JdbcTemplate jdbc;private final AccountService accounts;private final ObjectMapper json;
 public ProfileController(JdbcTemplate jdbc,AccountService accounts,ObjectMapper json){this.jdbc=jdbc;this.accounts=accounts;this.json=json;}
 @GetMapping("/api/account/profile") public JsonNode own(){return json.readTree(jdbc.queryForObject("select replica.editable_profile(?)",String.class,accounts.current().accountId()));}
 @PutMapping("/api/account/profile") public JsonNode edit(@RequestBody Edit value){
  if(value==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  return json.readTree(jdbc.queryForObject("select replica.update_profile(?,?,?,?,?,?)",String.class,accounts.current().accountId(),
    value.alias(),value.description(),optional(value.declaredUniversity()),optional(value.declaredCareer()),value.version()));
 }
 public record AvatarEdit(String avatar){}
 @PutMapping("/api/account/avatar") @ResponseStatus(HttpStatus.NO_CONTENT) public void avatar(@RequestBody AvatarEdit value){
  jdbc.queryForObject("select replica.set_avatar(?,?)",Object.class,accounts.current().accountId(),value.avatar());
 }
 private String optional(String value){return value==null||value.isBlank()?null:value.strip();}
 @GetMapping("/api/profiles/{accountId}") public JsonNode profile(@PathVariable UUID accountId){return json.readTree(jdbc.queryForObject("select replica.visible_profile(?,?)",String.class,accounts.current().accountId(),accountId));}
 @GetMapping("/api/profiles/{accountId}/activity") public Page activity(@PathVariable UUID accountId,
   @RequestParam(required=false) Instant beforeTime,@RequestParam(required=false) UUID beforeId,@RequestParam(defaultValue="20") int limit){
  if(limit<1||limit>50||(beforeTime==null)!=(beforeId==null))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  var rows=jdbc.query("select * from replica.profile_activity(?,?,?,?,?)",(rs,row)->new Activity(rs.getObject("id",UUID.class),rs.getString("kind"),rs.getObject("community_id",UUID.class),rs.getObject("post_id",UUID.class),rs.getString("title"),rs.getString("body"),rs.getTimestamp("created_at").toInstant()),
    accounts.current().accountId(),accountId,beforeTime==null?null:Timestamp.from(beforeTime),beforeId,limit+1);
  if(rows.size()<=limit)return new Page(rows,null,null);var visible=List.copyOf(rows.subList(0,limit));var last=visible.getLast();return new Page(visible,last.createdAt(),last.id());
 }
}
