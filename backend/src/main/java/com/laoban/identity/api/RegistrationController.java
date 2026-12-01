package com.laoban.identity.api;

import com.laoban.identity.application.model.IdentityResults.RegistrationStarted;
import com.laoban.identity.application.model.RegisterCommand;
import com.laoban.identity.application.port.in.RegistrationService;
import com.laoban.identity.application.port.in.UsernameUnavailableException;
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
@ConditionalOnProperty(name = "identity.enabled", havingValue = "true")
public class RegistrationController {
    private final RegistrationService service;

    public RegistrationController(RegistrationService service) {
        this.service = service;
    }

    public record Signup(
        @NotNull @Pattern(regexp = "[A-Za-z0-9_]{3,32}") String username,
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull @Size(min = 12, max = 72) String password,
        @NotBlank @Size(max = 100) String fullName) {}

    public record Resend(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String registrationToken) {}

    public record Verify(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String registrationToken,
        @NotNull @Pattern(regexp = "[0-9]{6}") String otp) {}

    @PostMapping("/register")
    public ResponseEntity<RegistrationStarted> register(@Valid @RequestBody Signup request, HttpServletRequest http) {
        try {
            var result = service.request(new RegisterCommand(request.username(), request.email(), request.password(),
                request.fullName()), http.getRemoteAddr());
            return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(result);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid registration data");
        }
    }

    @PostMapping("/verify-email/resend")
    public ResponseEntity<Void> resend(@Valid @RequestBody Resend request, HttpServletRequest http) {
        service.resend(request.email(), request.registrationToken(), http.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Void> verify(@Valid @RequestBody Verify request, HttpServletRequest http) {
        try {
            if (!service.verify(request.email(), request.registrationToken(), request.otp(), http.getRemoteAddr())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired verification");
            }
            return ResponseEntity.noContent().build();
        } catch (UsernameUnavailableException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username unavailable");
        }
    }
}
