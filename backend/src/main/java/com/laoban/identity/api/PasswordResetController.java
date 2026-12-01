package com.laoban.identity.api;

import com.laoban.identity.application.port.in.*;
import com.laoban.identity.application.model.IdentityResults.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth/password-reset")
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
public class PasswordResetController {
    private final PasswordResetService service;
    public PasswordResetController(PasswordResetService service){this.service=service;}
    public record Request(@NotBlank @Email @Size(max=254) String email){}
    public record Verify(@NotBlank @Email @Size(max=254) String email,@NotNull @Pattern(regexp="[0-9]{6}") String otp){}
    public record Confirm(@NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String actionToken,@NotNull @Size(min=12,max=72) String newPassword){}
    @PostMapping("/request")
    public ResponseEntity<Void> request(@Valid @RequestBody Request body,HttpServletRequest http){
        service.requestReset(body.email(),http.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }
    @PostMapping("/verify")
    public ResponseEntity<Verified> verify(@Valid @RequestBody Verify body,HttpServletRequest http){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.verifyReset(body.email(),body.otp(),http.getRemoteAddr())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or expired verification")));
    }
    @PostMapping("/confirm")
    public ResponseEntity<Void> confirm(@Valid @RequestBody Confirm body,HttpServletRequest http){
        if(!service.confirmReset(body.actionToken(),body.newPassword(),http.getRemoteAddr()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or expired action");
        return ResponseEntity.noContent().build();
    }
}

