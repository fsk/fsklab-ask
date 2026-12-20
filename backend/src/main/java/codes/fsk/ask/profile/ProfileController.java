package codes.fsk.ask.profile;

import codes.fsk.ask.auth.CurrentUser;
import codes.fsk.ask.profile.ProfileService.Availability;
import codes.fsk.ask.profile.ProfileService.OnboardingRequest;
import codes.fsk.ask.profile.ProfileService.OwnerProfile;
import codes.fsk.ask.profile.ProfileService.PublicProfile;
import codes.fsk.ask.profile.ProfileService.SearchResult;
import codes.fsk.ask.profile.ProfileService.SettingsRequest;
import codes.fsk.ask.profile.ProfileService.UpdateProfileRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class ProfileController {

    private final ProfileService profiles;
    private final CurrentUser currentUser;

    public ProfileController(ProfileService profiles, CurrentUser currentUser) {
        this.profiles = profiles;
        this.currentUser = currentUser;
    }

    @GetMapping("/api/public/profiles/search")
    public List<SearchResult> search(@RequestParam(name = "q", defaultValue = "") String query) {
        return profiles.search(query);
    }

    @GetMapping("/api/public/usernames/{username}/availability")
    public Availability availability(@PathVariable String username) {
        return profiles.availability(username);
    }

    @GetMapping("/api/public/profiles/{username}")
    public PublicProfile publicProfile(@PathVariable String username) {
        return profiles.publicProfile(username);
    }

    @PostMapping("/api/auth/onboarding")
    @ResponseStatus(HttpStatus.CREATED)
    public OwnerProfile onboard(@RequestBody OnboardingRequest request) {
        return profiles.onboard(currentUser.requireUserId(), request);
    }

    @GetMapping("/api/owner/profile")
    public OwnerProfile ownerProfile() {
        return profiles.ownerProfile(currentUser.requireUserId());
    }

    @PutMapping("/api/owner/profile")
    public OwnerProfile update(@RequestBody UpdateProfileRequest request) {
        return profiles.update(currentUser.requireUserId(), request);
    }

    @PutMapping("/api/owner/settings")
    public OwnerProfile settings(@RequestBody SettingsRequest request) {
        return profiles.updateSettings(currentUser.requireUserId(), request);
    }

    @PostMapping("/api/auth/avatar")
    public OwnerProfile uploadAvatar(@RequestParam("file") MultipartFile file) {
        return profiles.uploadAvatar(currentUser.requireUserId(), file);
    }

    @DeleteMapping("/api/auth/avatar")
    public OwnerProfile removeAvatar() {
        return profiles.removeAvatar(currentUser.requireUserId());
    }
}
