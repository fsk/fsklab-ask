package codes.fsk.ask.mail;

public record EmailMessage(String recipient, String subject, String htmlContent, String textContent) {
}
