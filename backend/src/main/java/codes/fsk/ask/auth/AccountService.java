package codes.fsk.ask.auth;

import codes.fsk.ask.analytics.AnalyticsEntities.UserActivity;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.analytics.AnalyticsRepositories.UserActivityRepository;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final UserRepository users;
    private final ProfileRepository profiles;
    private final UserActivityRepository activity;
    private final AppProperties properties;

    public AccountService(UserRepository users, ProfileRepository profiles,
                          UserActivityRepository activity, AppProperties properties) {
        this.users = users;
        this.profiles = profiles;
        this.activity = activity;
        this.properties = properties;
    }

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final String dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());

    @Transactional
    public UserAccount register(String email, String password, String name) {
        if (users.findActiveByEmail(email).isPresent()) {
            throw ApiException.conflict("EMAIL_TAKEN", "Bu e-posta adresiyle zaten bir hesap var. Giriş yapabilirsin.");
        }
        UserAccount user = new UserAccount("local:" + UUID.randomUUID(), email, name, null);
        user.setPasswordHash(passwordEncoder.encode(password));
        boolean admin = properties.adminEmailSet().contains(email.toLowerCase(Locale.ROOT));
        user.setRole(admin ? "ADMIN" : "USER");
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("EMAIL_TAKEN", "Bu e-posta adresiyle zaten bir hesap var. Giriş yapabilirsin.");
        }
    }

    @Transactional(readOnly = true)
    public UserAccount authenticate(String email, String password) {
        UserAccount user = users.findActiveByEmail(email).orElse(null);
        String hash = user == null || user.getPasswordHash() == null ? dummyHash : user.getPasswordHash();
        boolean matches = passwordEncoder.matches(password, hash);
        if (user == null || user.getPasswordHash() == null || !matches) {
            throw ApiException.unauthorized("E-posta veya şifre hatalı.");
        }
        return user;
    }

    @Transactional
    public UserAccount upsertFromIdentity(String subject, String email, String name, String pictureUrl) {
        UserAccount user = users.findByGoogleSubject(subject).orElse(null);
        if (user == null && email != null) {
            user = users.findActiveByEmail(email).orElse(null);
        }
        if (user == null) {
            user = new UserAccount(subject, trim(email, 320), trim(name, 120), trim(pictureUrl, 1000));
        } else {
            user.updateGoogleProfile(trim(email, 320), trim(name, 120), trim(pictureUrl, 1000));
        }
        boolean admin = email != null && properties.adminEmailSet().contains(email.toLowerCase(Locale.ROOT));
        user.setRole(admin ? "ADMIN" : "USER");
        user.touch();
        return users.save(user);
    }

    @Transactional
    public void recordActivity(UUID userId) {
        users.findById(userId).ifPresent(UserAccount::touch);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!activity.existsById(new AnalyticsEntitiesId(userId, today).id())) {
            try {
                activity.save(new UserActivity(userId, today));
            } catch (RuntimeException ignored) {
                // Concurrent requests may insert the same daily activity row.
            }
        }
    }

    private record AnalyticsEntitiesId(UUID userId, LocalDate day) {
        codes.fsk.ask.analytics.AnalyticsEntities.UserActivityId id() {
            return new codes.fsk.ask.analytics.AnalyticsEntities.UserActivityId(userId, day);
        }
    }

    @Transactional
    public void deleteAccount(UUID userId) {
        profiles.findByUserId(userId).ifPresent(this::deleteProfileFiles);
        profiles.findByUserId(userId).ifPresent(profiles::delete);
        users.findById(userId).ifPresent(user -> {
            user.markDeleted();
            users.save(user);
        });
    }

    private void deleteProfileFiles(Profile profile) {
        // Uploaded avatar files are removed by the profile service before account deletion.
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }
}
