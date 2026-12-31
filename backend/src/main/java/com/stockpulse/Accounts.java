package com.stockpulse;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/accounts")
public class Accounts implements UserDetailsService {
    enum Role { OWNER, STAFF }

    record NewAccount(@Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{2,39}") @NotBlank String username,
            @NotBlank @Size(max = 72) String password,
            @NotBlank @Size(max = 100) String fullName,
            @NotBlank @Size(max = 30) @Pattern(regexp = "[0-9+(). -]*[0-9][0-9+(). -]*") String phone,
            @NotBlank @Size(max = 80) String designation) {}

    record OwnerSignup(@Valid @NotNull NewAccount account, @NotBlank @Size(max = 128) String code) {}

    record Profile(@Size(max = 100) String fullName,
            @Size(max = 30) @Pattern(regexp = "[0-9+(). -]*") String phone,
            @Size(max = 80) String designation) {
        private static final Profile EMPTY = new Profile("", "", "");
    }

    record PasswordChange(@NotBlank @Size(max = 72) String currentPassword,
            @NotBlank @Size(max = 72) String newPassword) {}

    record CredentialState(UUID credentialVersion, boolean passwordChangeRequired) {}

    static final class AccountUser extends User {
        private final UUID credentialVersion;

        AccountUser(String username, String password, String role, UUID credentialVersion) {
            super(username, password, AuthorityUtils.createAuthorityList("ROLE_" + role));
            this.credentialVersion = credentialVersion;
        }

        UUID credentialVersion() {
            return credentialVersion;
        }
    }

    record StaffProfile(String username, Profile profile) {}

    private final JdbcClient sql;
    private final PasswordEncoder encoder;
    private final String ownerCode;
    private final String localOwnerHash;
    private final String localStaffHash;

    Accounts(JdbcClient sql, PasswordEncoder encoder,
            @Value("${STOCKPULSE_OWNER_SIGNUP_CODE:}") String ownerCode,
            @Value("${STOCKPULSE_OWNER_PASSWORD:}") String ownerPassword,
            @Value("${STOCKPULSE_STAFF_PASSWORD:}") String staffPassword) {
        this.sql = sql;
        this.encoder = encoder;
        this.ownerCode = ownerCode;
        if (!ownerCode.isEmpty() && !validCode(ownerCode)) {
            throw new IllegalArgumentException("Configure an owner signup code of 32 to 128 characters without whitespace");
        }
        if (!ownerPassword.isEmpty() && ownerPassword.equals(staffPassword)) {
            throw new IllegalArgumentException("Configure distinct owner and staff passwords");
        }
        localOwnerHash = localHash(ownerPassword);
        localStaffHash = localHash(staffPassword);
    }

    private String localHash(String password) {
        if (password.isEmpty()) return null;
        if (!validPassword(password)) throw new IllegalArgumentException("Passwords must be 12 to 72 UTF-8 bytes");
        return encoder.encode(password);
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        String key = username.toLowerCase(Locale.ROOT);
        if ("owner".equals(key) && localOwnerHash != null) {
            return User.withUsername(key).password(localOwnerHash).roles(Role.OWNER.name()).build();
        }
        if ("staff".equals(key) && localStaffHash != null) {
            return User.withUsername(key).password(localStaffHash).roles(Role.STAFF.name()).build();
        }
        return sql.sql("SELECT username, password_hash, role, credential_version FROM account WHERE username=?")
                .param(key).query((row, index) -> new AccountUser(row.getString("username"),
                        row.getString("password_hash"), row.getString("role"), row.getObject("credential_version", UUID.class)))
                .optional().orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    @PostMapping("/OWNER")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void signupOwner(@Valid @RequestBody OwnerSignup input) {
        if (ownerCode.isEmpty() || !MessageDigest.isEqual(bytes(ownerCode), bytes(input.code()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Signup code is invalid or signup is disabled");
        }
        createAccount(Role.OWNER, input.account());
    }

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void createStaff(@Valid @RequestBody NewAccount input) {
        createAccount(Role.STAFF, input);
    }

    private void createAccount(Role role, NewAccount input) {
        if (!validPassword(input.password())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a password of 12 to 72 UTF-8 bytes");
        }
        String username = input.username().toLowerCase(Locale.ROOT);
        if ("owner".equals(username) || "staff".equals(username)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Choose a different username");
        }
        try {
            sql.sql("""
                    INSERT INTO account (username, password_hash, role, password_change_required)
                    VALUES (?, ?, ?, ?)
                    """).params(username, encoder.encode(input.password()), role.name(), role == Role.STAFF).update();
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Choose a different username", exception);
        }
        writeProfile(username, new Profile(input.fullName(), input.phone(), input.designation()));
    }

    Optional<CredentialState> credentialState(String username) {
        return sql.sql("""
                SELECT credential_version, password_change_required FROM account WHERE username=?
                """).param(username).query(CredentialState.class).optional();
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(Authentication auth, @Valid @RequestBody PasswordChange input, HttpServletRequest request) {
        if (!(auth.getPrincipal() instanceof AccountUser user)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This local account password is configured by the operator");
        }
        if (!validPassword(input.newPassword()) || input.currentPassword().equals(input.newPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a different password of 12 to 72 UTF-8 bytes");
        }
        var current = sql.sql("SELECT password_hash FROM account WHERE username=? AND credential_version=?")
                .params(user.getUsername(), user.credentialVersion()).query(String.class).optional();
        if (current.isEmpty() || !encoder.matches(input.currentPassword(), current.get())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The current password is incorrect");
        }
        int changed = sql.sql("""
                UPDATE account SET password_hash=?, password_change_required=false,
                    credential_version=gen_random_uuid()
                WHERE username=? AND credential_version=?
                """).params(encoder.encode(input.newPassword()), user.getUsername(), user.credentialVersion()).update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Your password changed. Sign in again.");
        }
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    @GetMapping("/profile")
    Profile profile(Authentication account) {
        return profileFor(account.getName());
    }

    @PutMapping("/profile")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveProfile(Authentication account, @Valid @RequestBody Profile profile) {
        writeProfile(account.getName(), profile);
    }

    private void writeProfile(String username, Profile profile) {
        sql.sql("""
                INSERT INTO account_profile (username, full_name, phone, designation)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (username) DO UPDATE SET full_name=EXCLUDED.full_name,
                    phone=EXCLUDED.phone, designation=EXCLUDED.designation
                """).params(username, clean(profile.fullName()), clean(profile.phone()),
                clean(profile.designation())).update();
    }

    @GetMapping("/staff")
    List<StaffProfile> staffProfiles() {
        return sql.sql("""
                SELECT staff.username, p.full_name, p.phone, p.designation
                FROM (
                    SELECT username FROM account WHERE role='STAFF'
                    UNION ALL SELECT 'staff' WHERE ?
                ) staff
                LEFT JOIN account_profile p ON p.username=staff.username
                ORDER BY staff.username
                """).param(localStaffHash != null)
                .query((row, index) -> new StaffProfile(row.getString("username"), new Profile(
                        clean(row.getString("full_name")), clean(row.getString("phone")),
                        clean(row.getString("designation"))))).list();
    }

    private Profile profileFor(String username) {
        return sql.sql("""
                SELECT full_name, phone, designation FROM account_profile WHERE username=?
                """).param(username).query(Profile.class).optional().orElse(Profile.EMPTY);
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static boolean validCode(String code) {
        return code.length() >= 32 && code.length() <= 128 && code.chars().noneMatch(Character::isWhitespace);
    }

    private static boolean validPassword(String password) {
        int length = bytes(password).length;
        return !password.isBlank() && length >= 12 && length <= 72;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
