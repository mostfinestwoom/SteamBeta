package com.example.steambeta.backend.community;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class CommunityController {
    private final CommunityService community;

    public CommunityController(CommunityService community) {
        this.community = community;
    }

    @GetMapping("/api/me/communities")
    public List<CommunityService.Community> mine() {
        return community.mine();
    }

    @GetMapping("/api/communities")
    public List<CommunityService.OpenCommunity> open() { return community.open(); }

    @PostMapping("/api/communities")
    @ResponseStatus(HttpStatus.CREATED)
    public CommunityService.Community createCommunity(@RequestBody CommunityService.CommunityDraft draft) {
        return community.createCommunity(draft);
    }

    @PutMapping("/api/communities/{communityId}/membership")
    public CommunityService.Community join(@PathVariable UUID communityId) { return community.join(communityId); }

    @DeleteMapping("/api/communities/{communityId}/membership")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable UUID communityId) { community.leave(communityId); }

    @GetMapping("/api/communities/{communityId}/posts")
    public CommunityService.Page posts(@PathVariable UUID communityId,
                                      @RequestParam(required = false) Instant beforeTime,
                                      @RequestParam(required = false) UUID beforeId,
                                      @RequestParam(required = false) UUID tagId,
                                      @RequestParam(defaultValue = "") String query,
                                      @RequestParam(defaultValue = "recent") String order,
                                      @RequestParam(required = false) Long beforeScore,
                                      @RequestParam(defaultValue = "20") int limit) {
        return community.posts(communityId, beforeTime, beforeId, limit,tagId,query,order,beforeScore);
    }
    @PutMapping("/api/communities/{communityId}/posts/{postId}/vote")
    public CommunityService.VoteResult vote(@PathVariable UUID communityId,@PathVariable UUID postId,@RequestBody CommunityService.Vote vote){
        if(vote==null||vote.value()==null||vote.value()==0)throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST);
        return community.vote(communityId,postId,vote.value());
    }
    @DeleteMapping("/api/communities/{communityId}/posts/{postId}/vote")
    public CommunityService.VoteResult unvote(@PathVariable UUID communityId,@PathVariable UUID postId){return community.vote(communityId,postId,0);}

    @PostMapping("/api/communities/{communityId}/posts")
    @ResponseStatus(HttpStatus.CREATED)
    public CommunityService.Post create(@PathVariable UUID communityId,
                                        @RequestBody CommunityService.Draft draft) {
        return community.create(communityId, draft);
    }

    @PatchMapping("/api/communities/{communityId}/posts/{postId}")
    public CommunityService.Post editPost(@PathVariable UUID communityId, @PathVariable UUID postId,
                                           @RequestBody CommunityService.PostEdit edit) {
        return community.editPost(communityId, postId, edit);
    }

    @DeleteMapping("/api/communities/{communityId}/posts/{postId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePost(@PathVariable UUID communityId, @PathVariable UUID postId) { community.deletePost(communityId, postId); }

    @GetMapping("/api/communities/{communityId}/posts/{postId}/comments")
    public List<CommunityService.Comment> comments(@PathVariable UUID communityId, @PathVariable UUID postId) {
        return community.comments(communityId, postId);
    }

    @PostMapping("/api/communities/{communityId}/posts/{postId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommunityService.Comment createComment(@PathVariable UUID communityId, @PathVariable UUID postId,
                                                    @RequestBody CommunityService.CommentDraft draft) {
        return community.createComment(communityId, postId, draft);
    }

    @PatchMapping("/api/communities/{communityId}/comments/{commentId}")
    public CommunityService.Comment editComment(@PathVariable UUID communityId, @PathVariable UUID commentId,
                                                  @RequestBody CommunityService.CommentDraft draft) {
        return community.editComment(communityId, commentId, draft);
    }

    @DeleteMapping("/api/communities/{communityId}/comments/{commentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteComment(@PathVariable UUID communityId, @PathVariable UUID commentId) { community.deleteComment(communityId, commentId); }

    @PostMapping("/api/communities/{communityId}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public java.util.UUID report(@PathVariable UUID communityId, @RequestBody CommunityService.ReportDraft draft) {
        return community.report(communityId, draft);
    }

    @GetMapping("/api/communities/{communityId}/moderation/reports")
    public Object reports(@PathVariable UUID communityId,
                          @RequestParam(defaultValue = "false") boolean page,
                          @RequestParam(defaultValue = "OPEN") String status,
                          @RequestParam(required = false) Instant beforeTime,
                          @RequestParam(required = false) UUID beforeId,
                          @RequestParam(defaultValue = "10") int limit) {
        return page ? community.reportsPage(communityId, status, beforeTime, beforeId, limit) : community.reports(communityId);
    }

    @PostMapping("/api/communities/{communityId}/moderation/hide")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hide(@PathVariable UUID communityId, @RequestBody CommunityService.Moderation request) {
        community.hide(communityId, request);
    }

    @PostMapping("/api/communities/{communityId}/moderation/reports/{reportId}/resolution")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resolve(@PathVariable UUID communityId, @PathVariable UUID reportId,
                        @RequestBody CommunityService.Resolution resolution) {
        community.resolve(communityId, reportId, resolution);
    }

    @PostMapping("/api/communities/{communityId}/moderation/reports/{reportId}/hide")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hideReported(@PathVariable UUID communityId, @PathVariable UUID reportId,
                             @RequestBody CommunityService.Resolution resolution) {
        community.hideReported(communityId, reportId, resolution);
    }
}
