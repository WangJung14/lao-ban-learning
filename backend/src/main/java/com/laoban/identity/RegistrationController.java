package com.laoban.identity;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class RegistrationController {
    private final RegistrationService service;
    private final IdentityOtpMailer mail;
    public RegistrationController(RegistrationService service,IdentityOtpMailer mail){this.service=service;this.mail=mail;}
    public record Signup(@NotBlank @Email @Size(max=254) String email){}
    public record Verify(@NotBlank @Email @Size(max=254) String email,@NotNull @Pattern(regexp="[0-9]{6}") String otp,@NotNull @Size(min=12,max=72) String password){}
    @PostMapping({"/register","/verify-email/resend"})
    public ResponseEntity<Void> register(@Valid @RequestBody Signup request,HttpServletRequest http){
        service.request(request.email(),http.getRemoteAddr()).ifPresent(delivery->mail.send(delivery,"Xac minh email"));
        return ResponseEntity.accepted().build();
    }
    @PostMapping("/verify-email")
    public ResponseEntity<Void> verify(@Valid @RequestBody Verify request,HttpServletRequest http){
        if(!service.verify(request.email(),request.otp(),request.password(),http.getRemoteAddr()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or expired verification");
        return ResponseEntity.noContent().build();
    }
}
