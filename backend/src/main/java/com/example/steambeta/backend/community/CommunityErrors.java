package com.example.steambeta.backend.community;

import java.sql.SQLException;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {CommunityController.class, CommunityAdminController.class,ProfileController.class})
public class CommunityErrors {
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException failure) {
        String state = failure.getMostSpecificCause() instanceof SQLException sql ? sql.getSQLState() : "";
        return switch (state == null ? "" : state) {
            case "P1401" -> ResponseEntity.status(401).body(Map.of("error", "session_required"));
            case "P1404" -> ResponseEntity.status(404).body(Map.of("error", "community_unavailable"));
            case "P1409" -> {
                String detail=failure.getMostSpecificCause().getMessage();
                String code="request_conflict";
                for(String allowed:java.util.List.of("last_administrator","stale_profile","stale_community","tag_name_conflict","post_request_conflict","report_already_open"))
                    if(detail!=null&&detail.contains(allowed)){code=allowed;break;}
                yield ResponseEntity.status(409).body(Map.of("error",code));
            }
            case "22023", "23514", "23502" -> ResponseEntity.badRequest().body(Map.of("error", "invalid_request"));
            default -> ResponseEntity.internalServerError().body(Map.of("error", "community_unavailable"));
        };
    }
}
