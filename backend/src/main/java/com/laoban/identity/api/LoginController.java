package com.laoban.identity.api;

import com.laoban.identity.application.port.in.*;
import com.laoban.identity.application.model.IdentityResults.*;

import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
public class LoginController {
    private final LoginService service;
    public LoginController(LoginService service){this.service=service;}
    public record Login(@NotBlank @Email @Size(max=254) String email,@NotNull @Size(max=72) String password){}
    @PostMapping("/auth/login")
    public ResponseEntity<Tokens> login(@Valid @RequestBody Login request,HttpServletRequest http){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.login(request.email(),request.password(),http.getRemoteAddr())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials")));
    }
    public record Refresh(@NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String refreshToken){}
    @PostMapping("/auth/refresh")
    public ResponseEntity<Tokens> refresh(@Valid @RequestBody Refresh request,HttpServletRequest http){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.refresh(request.refreshToken(),http.getRemoteAddr())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid refresh token")));
    }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
    @GetMapping("/me")
    public Me me(@AuthenticationPrincipal Jwt jwt){
        return service.me(UUID.fromString(jwt.getSubject())).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid session"));
    }
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt jwt){
        service.logout(UUID.fromString(jwt.getSubject()),UUID.fromString(jwt.getClaimAsString("sid")));
        return ResponseEntity.noContent().build();
    }
}

