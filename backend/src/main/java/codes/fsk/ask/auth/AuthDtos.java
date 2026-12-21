package codes.fsk.ask.auth;

import jakarta.validation.constraints.NotBlank;

public final class AuthDtos {

    private AuthDtos() {}

    public record DevLoginRequest(@NotBlank String email, String name) {}

    public record RegisterRequest(String email, String username) {}

    public record LoginRequest(String email, String password) {}

    public record DeleteAccountRequest(String confirmation) {}

    public record EmailRequest(String email) {}

    public record TokenRequest(String token) {}

    public record VerificationConfirmRequest(String token, String username, String password, String passwordConfirmation) {}

    public record PasswordResetRequest(String token, String password, String passwordConfirmation) {}
}
