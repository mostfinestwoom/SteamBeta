package com.example.steambeta.backend.community;

import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/communities/{communityId}")
public class CommunityAdminController {
    private final CommunityAdminService service;
    public CommunityAdminController(CommunityAdminService service){this.service=service;}
    @GetMapping("/administration") public JsonNode administration(@PathVariable UUID communityId){return service.administration(communityId);}
    @PutMapping @ResponseStatus(HttpStatus.NO_CONTENT)
    public void settings(@PathVariable UUID communityId,@RequestBody CommunityAdminService.Settings value){service.settings(communityId,value);}
    @PutMapping("/members") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void member(@PathVariable UUID communityId,@RequestBody CommunityAdminService.Member value){service.member(communityId,value);}
    @GetMapping("/tags") public JsonNode tags(@PathVariable UUID communityId){return service.tags(communityId);}
    @PutMapping("/tags") public UUID tag(@PathVariable UUID communityId,@RequestBody CommunityAdminService.Tag value){return service.tag(communityId,value);}
    @PutMapping("/posts/{postId}/tags") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assign(@PathVariable UUID communityId,@PathVariable UUID postId,@RequestBody CommunityAdminService.Tags value){service.assign(communityId,postId,value);}
    @GetMapping("/report") public JsonNode report(@PathVariable UUID communityId){return service.report(communityId);}
    @GetMapping("/context") public JsonNode context(@PathVariable UUID communityId){return service.context(communityId);}
}
