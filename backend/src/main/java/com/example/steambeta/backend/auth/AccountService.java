package com.example.steambeta.backend.auth;

import com.example.steambeta.backend.library.LibraryDtos;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountService {
    public record Registration(String login, String password, String alias,
                               String declaredUniversity, String declaredCareer) {}
    public record PasswordChange(String current, String replacement) {}
    public record Created(UUID accountId) {}
    public record Profile(UUID accountId, String alias, String declaredUniversity,
                          String declaredCareer, boolean institutionalIdentityVerified) {}
    private record ProfileRow(Profile profile, UUID studentId, String academicUniversityName) {}

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;

    public AccountService(JdbcTemplate jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    public AccountPrincipal current() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountPrincipal principal)) {
            throw new AuthenticationCredentialsNotFoundException("Session required");
        }
        return principal;
    }

    @Transactional
    public Created register(Registration request) {
        if (request == null || request.login() == null || request.password() == null) {
            throw invalidRegistration();
        }
        String login = request.login().strip().toLowerCase(Locale.ROOT);
        if (!login.matches("[a-z0-9][a-z0-9._@-]{2,79}")
                || !acceptable(request.password())) {
            throw invalidRegistration();
        }
        String alias = text(request.alias(), 2, 60);
        String university = optionalText(request.declaredUniversity());
        String career = optionalText(request.declaredCareer());
        try {
            UUID accountId = jdbc.queryForObject(
                    "select replica.register_account(?, ?, ?, ?, ?)", UUID.class,
                    login, passwords.encode(request.password()), alias, university, career);
            return new Created(accountId);
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "login_unavailable");
        }
    }

    // shortcut: las demás sesiones abiertas siguen válidas, añadir un SessionRegistry cuando haya servidor público.
    @Transactional
    public void changePassword(PasswordChange change) {
        if (change == null || change.current() == null || change.replacement() == null || !acceptable(change.replacement())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid_password");
        }
        // El hash se borra del principal al iniciar sesión, así que se vuelve a leer.
        String stored = jdbc.query("select password_hash from replica.lookup_access_account(?)",
                        (rs, row) -> rs.getString(1), current().getUsername()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (!passwords.matches(change.current(), stored)
                || !Boolean.TRUE.equals(jdbc.queryForObject("select replica.change_password(?, ?, ?)", Boolean.class,
                        current().accountId(), stored, passwords.encode(change.replacement())))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid_password");
        }
    }

    private static boolean acceptable(String password) {
        return password.codePointCount(0, password.length()) >= 12
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    public Profile me() {
        return profile().profile();
    }

    // Keep the original login and /api/me response usable by the academic client.
    public LibraryDtos.Identity sessionIdentity() {
        var row = profile();
        String university = row.academicUniversityName() != null
                ? row.academicUniversityName() : "Datos institucionales sin verificar";
        return new LibraryDtos.Identity(row.studentId(), row.profile().alias(), university);
    }

    private ProfileRow profile() {
        UUID id = current().accountId();
        var profiles = jdbc.query("select * from replica.read_account_profile(?)", (rs, row) ->
                new ProfileRow(new Profile(rs.getObject("account_id", UUID.class), rs.getString("alias"),
                        rs.getString("declared_university"), rs.getString("declared_career"), false),
                        rs.getObject("student_id", UUID.class), rs.getString("academic_university_name")), id);
        return profiles.stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : text(value, 1, 120);
    }

    private static String text(String value, int minimum, int maximum) {
        if (value == null) {
            throw invalidRegistration();
        }
        String result = value.strip();
        int length = result.codePointCount(0, result.length());
        if (length < minimum || length > maximum) {
            throw invalidRegistration();
        }
        return result;
    }

    private static ResponseStatusException invalidRegistration() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid_registration");
    }
}
