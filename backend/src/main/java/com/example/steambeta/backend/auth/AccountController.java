package com.example.steambeta.backend.auth;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class AccountController {
    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountService.Created register(@RequestBody AccountService.Registration registration) {
        return accounts.register(registration);
    }

    @PutMapping("/api/account/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void password(@RequestBody AccountService.PasswordChange change) {
        accounts.changePassword(change);
    }

    @GetMapping("/api/account")
    public AccountService.Profile me() {
        return accounts.me();
    }
}
