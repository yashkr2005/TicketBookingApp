package com.tatkal.booking.user.controller;

import com.tatkal.booking.user.dto.MfaLoginRequest;
import com.tatkal.booking.user.dto.MfaSetupResponse;
import com.tatkal.booking.user.dto.MfaVerifyRequest;
import org.springframework.web.bind.annotation.RequestMapping;
import com.tatkal.booking.user.service.UserService;
import com.tatkal.booking.user.dto.LoginRequestDto;
import com.tatkal.booking.user.dto.RegisterRequestDto;
import com.tatkal.booking.user.dto.AuthResponseDto;
import com.tatkal.booking.security.mfa.MfaService;
import com.tatkal.booking.user.entity.User;
import org.springframework.http.ResponseCookie;
import com.tatkal.booking.user.repository.UserRepository;
import java.time.Duration;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.util.Map;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import com.tatkal.booking.user.dto.UserResponseDto;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.UUID;
@RestController
@RequestMapping("/api")
public class UserController {
    private final UserService userService;
    private final MfaService mfaService;
    private final UserRepository userRepository;
    private final StringRedisTemplate redisTemplate;
    private final int jwtExpirationMs;
    private final boolean cookieSecure;

    public UserController(UserService userService,
                          MfaService mfaService,
                          UserRepository userRepository,
                          StringRedisTemplate redisTemplate,
                          @Value("${app.jwt.expiration-ms}") int jwtExpirationMs,
                          @Value("${app.cookie.secure:false}") boolean cookieSecure) {
        this.userService = userService;
        this.mfaService = mfaService;
        this.userRepository = userRepository;
        this.redisTemplate = redisTemplate;
        this.jwtExpirationMs = jwtExpirationMs;
        this.cookieSecure = cookieSecure;
    }

    @PostMapping("/auth/register")
    public ResponseEntity<AuthResponseDto> register(@Valid @RequestBody RegisterRequestDto request,
                                                   jakarta.servlet.http.HttpServletResponse response) {
        AuthResponseDto body = userService.register(request);
        setAuthCookie(response, body.token());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @PostMapping("/auth/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequestDto request,
                                                jakarta.servlet.http.HttpServletResponse response) {
        User user = userService.authenticate(request.email(), request.password());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid email or password"));
        }
        if (user.isMfaEnabled()) {
            String preAuthToken = UUID.randomUUID().toString();
            redisTemplate.opsForValue().set("pre-auth:" + preAuthToken, user.getEmail(),
                    Duration.ofMinutes(3));
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(Map.of("status", "MFA_REQUIRED", "preAuthToken", preAuthToken));
        }
        String token = userService.generateTokenFor(user);
        setAuthCookie(response, token);
        return ResponseEntity.ok(Map.of("status", "SUCCESS"));
    }

    @PostMapping("/auth/login/mfa")
    public ResponseEntity<?> verifyMfa(@Valid @RequestBody MfaLoginRequest request,
                                       jakarta.servlet.http.HttpServletResponse response) {
        String email = redisTemplate.opsForValue().get("pre-auth:" + request.preAuthToken());
        if (email == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please login again."));
        }
        User user = userRepository.findByEmail(email).orElse(null);
        if (user == null || user.getMfaSecret() == null
                || !mfaService.verifyCode(user.getMfaSecret(), request.code())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid authenticator code"));
        }
        redisTemplate.delete("pre-auth:" + request.preAuthToken());
        String token = userService.generateTokenFor(user);
        setAuthCookie(response, token);
        return ResponseEntity.ok(Map.of("status", "SUCCESS"));
    }

    @PostMapping("/auth/mfa/setup")
    public ResponseEntity<MfaSetupResponse> setupMfa(org.springframework.security.core.Authentication authentication) {
        String email = authentication.getName();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("User not found"));
        String secret = mfaService.generateSecret();
        user.setMfaSecret(secret);
        user.setMfaEnabled(false);
        userRepository.save(user);
        String uri = mfaService.getQrCodeUri(secret, email);
        return ResponseEntity.ok(new MfaSetupResponse(secret, uri));
    }

    @PostMapping("/auth/mfa/verify")
    public ResponseEntity<?> enableMfa(@Valid @RequestBody MfaVerifyRequest request,
                                       org.springframework.security.core.Authentication authentication) {
        String email = authentication.getName();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("User not found"));
        if (user.getMfaSecret() == null || !mfaService.verifyCode(user.getMfaSecret(), request.code())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid authenticator code"));
        }
        user.setMfaEnabled(true);
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("status", "MFA_ENABLED"));
    }
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(jakarta.servlet.http.HttpServletResponse response) {
        clearAuthCookie(response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/me")
    public ResponseEntity<UserResponseDto> me() {
        return ResponseEntity.ok(userService.getProfile());
    }

    @GetMapping("/admin/ping")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<String> adminPing() {
        return ResponseEntity.ok("admin-ok");
    }

    private void setAuthCookie(jakarta.servlet.http.HttpServletResponse response, String token) {
        if (token == null) return;
        // Single, authoritative Set-Cookie header (HttpOnly + Secure + SameSite) to avoid
        // duplicate/conflicting cookie attributes from the servlet container.
        ResponseCookie cookie = ResponseCookie.from("tatkal_token", token)
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ofMillis(jwtExpirationMs))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearAuthCookie(jakarta.servlet.http.HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from("tatkal_token", "")
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}