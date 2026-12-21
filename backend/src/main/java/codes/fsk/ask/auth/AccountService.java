package codes.fsk.ask.auth;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.analytics.AnalyticsRepositories.UserActivityRepository;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.profile.ProfileService;
import codes.fsk.ask.profile.UsernamePolicy;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountService {

    private final UserRepository users;
    private final ProfileRepository profiles;
    private final ProfileService profileService;
    private final UserActivityRepository activity;
    private final AppProperties properties;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final String dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());

    @Transactional
    public UserAccount register(String email, String password, String name) {
        boolean emailTaken = users.findActiveByEmail(email).isPresent();
        if (emailTaken) {
            throw ApiException.conflict("EMAIL_TAKEN", "Bu e-posta adresiyle zaten bir hesap var. Giriş yapabilirsin.");
        }
        String subject = "local:" + UUID.randomUUID();
        UserAccount user = new UserAccount(subject, email, name, null);
        String passwordHash = passwordEncoder.encode(password);
        user.setPasswordHash(passwordHash);
        String normalizedEmail = email.toLowerCase(Locale.ROOT);
        boolean admin = properties.adminEmailSet().contains(normalizedEmail);
        user.setRole(admin ? "ADMIN" : "USER");
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("EMAIL_TAKEN", "Bu e-posta adresiyle zaten bir hesap var. Giriş yapabilirsin.");
        }
    }

    @Transactional(readOnly = true)
    public Optional<UserAccount> findByLoginIdentifier(String identifier) {
        boolean prefixedUsername = identifier.startsWith("@") && identifier.indexOf('@', 1) < 0;
        String candidate = prefixedUsername ? identifier.substring(1) : identifier;
        boolean emailIdentifier = !prefixedUsername && candidate.contains("@");
        if (emailIdentifier) {
            return users.findActiveByEmail(candidate);
        }
        if (!UsernamePolicy.validFormat(candidate)) {
            return Optional.empty();
        }
        String normalizedUsername = UsernamePolicy.normalize(candidate);
        return profiles.findByUsernameNormalized(normalizedUsername)
                .flatMap(profile -> users.findById(profile.getUserId()))
                .filter(user -> !user.isDeleted());
    }

    @Transactional(readOnly = true)
    public UserAccount authenticate(String identifier, String password) {
        UserAccount user = findByLoginIdentifier(identifier).orElse(null);
        boolean passwordMissing = user == null || user.getPasswordHash() == null;
        String hash = passwordMissing ? dummyHash : user.getPasswordHash();
        boolean matches = passwordEncoder.matches(password, hash);
        boolean invalidCredentials = passwordMissing || !matches;
        if (invalidCredentials) {
            throw ApiException.unauthorized("E-posta, kullanıcı adı veya şifre hatalı.");
        }
        return user;
    }

    @Transactional
    public UserAccount upsertFromIdentity(String subject, String email, String name, String pictureUrl) {
        UserAccount user = users.findByGoogleSubject(subject).orElse(null);
        boolean lookupByEmail = user == null && email != null;
        if (lookupByEmail) {
            user = users.findActiveByEmail(email).orElse(null);
        }
        if (user == null) {
            String trimmedEmail = trim(email, 320);
            String trimmedName = trim(name, 120);
            String trimmedPictureUrl = trim(pictureUrl, 1000);
            user = new UserAccount(subject, trimmedEmail, trimmedName, trimmedPictureUrl);
        } else {
            String trimmedEmail = trim(email, 320);
            String trimmedName = trim(name, 120);
            String trimmedPictureUrl = trim(pictureUrl, 1000);
            user.updateGoogleProfile(trimmedEmail, trimmedName, trimmedPictureUrl);
        }
        boolean admin = false;
        if (email != null) {
            String normalizedEmail = email.toLowerCase(Locale.ROOT);
            admin = properties.adminEmailSet().contains(normalizedEmail);
        }
        user.setRole(admin ? "ADMIN" : "USER");
        user.markEmailVerified();
        user.touch();
        return users.save(user);
    }

    @Transactional
    public void recordActivity(UUID userId) {
        Optional<UserAccount> user = users.findById(userId);
        if (user.isEmpty()) {
            return;
        }
        user.get().touch();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        activity.insertIfAbsent(userId, today);
    }

    @Transactional
    public void deleteAccount(UUID userId) {
        profiles.findLockedByUserId(userId).ifPresent(profile -> {
            profileService.queueAvatarDeletion(profile);
            profiles.delete(profile);
            profiles.flush();
        });
        users.findById(userId).ifPresent(user -> {
            user.markDeleted();
            users.save(user);
        });
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        boolean tooLong = trimmed.length() > max;
        return tooLong ? trimmed.substring(0, max) : trimmed;
    }
}
