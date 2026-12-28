package com.smartdesk.web;

import com.smartdesk.model.*;
import com.smartdesk.repo.*;
import com.smartdesk.security.JwtService;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final UserRepository users;
    private final CustomerRepository customers;
    private final EngineerRepository engineers;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public record LoginRequest(String username, String password) {}
    public record RegisterRequest(String username, String password, String fullName, String email, String phone, String accountNo, String branch) {}

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest r) {
        User u = r.username() == null ? null : users.findByUsername(r.username().trim()).orElse(null);
        if (u == null || !u.isActive() || r.password() == null || !encoder.matches(r.password(), u.getPasswordHash()))
            return ResponseEntity.status(401).body(Map.of("error", "Invalid username or password"));
        return ResponseEntity.ok(session(u));
    }

    /** Self-service customer sign-up. */
    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest r) {
        if (r.username() == null || r.username().isBlank() || r.password() == null || r.password().length() < 4)
            return ResponseEntity.badRequest().body(Map.of("error", "Username and a password of 4+ characters are required"));
        if (users.existsByUsername(r.username().trim()))
            return ResponseEntity.status(409).body(Map.of("error", "Username already taken"));
        User u = new User();
        u.setUsername(r.username().trim());
        u.setPasswordHash(encoder.encode(r.password()));
        u.setFullName(r.fullName() == null || r.fullName().isBlank() ? r.username() : r.fullName());
        u.setEmail(r.email());
        u.setRole(Role.CUSTOMER);
        u = users.save(u);
        Customer c = new Customer();
        c.setUserId(u.getId());
        c.setName(u.getFullName());
        c.setEmail(r.email());
        c.setPhone(r.phone());
        c.setAccountNo(r.accountNo() == null || r.accountNo().isBlank() ? "AC" + (100000 + u.getId()) : r.accountNo());
        c.setBranch(r.branch() == null || r.branch().isBlank() ? "Mumbai Main" : r.branch());
        customers.save(c);
        return ResponseEntity.ok(session(u));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal User me) {
        if (me == null) return ResponseEntity.status(401).body(Map.of("error", "Not logged in"));
        return ResponseEntity.ok(userMap(me));
    }

    private Map<String, Object> session(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", jwt.generate(u));
        m.put("user", userMap(u));
        return m;
    }

    private Map<String, Object> userMap(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("fullName", u.getFullName());
        m.put("role", u.getRole());
        engineers.findByUserId(u.getId()).ifPresent(e -> m.put("engineerId", e.getId()));
        customers.findByUserId(u.getId()).ifPresent(c -> m.put("customerId", c.getId()));
        return m;
    }
}
