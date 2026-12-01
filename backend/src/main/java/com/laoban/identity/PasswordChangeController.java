package com.laoban.identity;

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
import static com.laoban.identity.AccountActionService.Purpose.PASSWORD_CHANGE;

@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
@RestController
@RequestMapping("/api/v1/auth/password-change")
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
public class PasswordChangeController {
    private final AccountActionService service;
    private final IdentityOtpMailer mail;
    public PasswordChangeController(AccountActionService service,IdentityOtpMailer mail){this.service=service;this.mail=mail;}
    public record Request(@NotNull @Size(max=72) String currentPassword){}
    public record Verify(@NotNull @Pattern(regexp="[0-9]{6}") String otp){}
    public record Confirm(@NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String actionToken,@NotNull @Size(min=12,max=72) String newPassword){}
    private UUID user(Jwt jwt){return UUID.fromString(jwt.getSubject());}
    private UUID session(Jwt jwt){return UUID.fromString(jwt.getClaimAsString("sid"));}
    @PostMapping("/request")
    public ResponseEntity<Void> request(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Request body,HttpServletRequest http){
        var result=service.requestAuthenticated(user(jwt),session(jwt),body.currentPassword(),PASSWORD_CHANGE,http.getRemoteAddr());
        if(!result.authorized())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid password or request");
        result.delivery().ifPresent(d->mail.send(d,"Doi mat khau"));
        return ResponseEntity.accepted().build();
    }
    @PostMapping("/verify")
    public ResponseEntity<AccountActionService.Verified> verify(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Verify body,HttpServletRequest http){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.verifyAuthenticated(user(jwt),session(jwt),PASSWORD_CHANGE,body.otp(),http.getRemoteAddr())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or expired verification")));
    }
    @PostMapping("/confirm")
    public ResponseEntity<Void> confirm(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Confirm body,HttpServletRequest http){
        if(!service.confirmChange(user(jwt),session(jwt),body.actionToken(),body.newPassword(),http.getRemoteAddr()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or expired action");
        return ResponseEntity.noContent().build();
    }
}
