package codes.fsk.ask.mail;

public interface EmailSender {

    EmailDeliveryResult send(EmailMessage message);
}
