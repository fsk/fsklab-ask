package codes.fsk.ask.mail;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class EmailTemplates {

    public static final String VERIFICATION_SUBJECT = "E-posta adresini doğrula | ask";
    public static final String RESET_SUBJECT = "Şifreni sıfırla | ask";

    public EmailMessage verification(String recipient, String link) {
        String html = render(
                "Aramıza hoş geldin!",
                "ask hesabını kullanmaya başlamak için e-posta adresini doğrulaman yeterli.",
                "E-posta adresimi doğrula",
                link,
                "Bu bağlantı 24 saat boyunca geçerlidir.",
                "Eğer bu hesabı sen oluşturmadıysan bu e-postayı dikkate almayabilirsin.");
        String text = """
                Aramıza hoş geldin!

                ask hesabını kullanmaya başlamak için e-posta adresini doğrulaman yeterli.

                E-posta adresimi doğrula:
                %s

                Bu bağlantı 24 saat boyunca geçerlidir.

                Eğer bu hesabı sen oluşturmadıysan bu e-postayı dikkate almayabilirsin.

                ask • fsk.codes
                """.formatted(link);
        return new EmailMessage(recipient, VERIFICATION_SUBJECT, html, text);
    }

    public EmailMessage passwordReset(String recipient, String link) {
        String html = render(
                "Şifreni mi unuttun?",
                "Hesabın için bir şifre sıfırlama talebi aldık. Aşağıdaki butona tıklayarak yeni şifreni belirleyebilirsin.",
                "Şifremi sıfırla",
                link,
                "Bu bağlantı 15 dakika boyunca geçerlidir.",
                "Bu talebi sen oluşturmadıysan herhangi bir işlem yapmana gerek yok. Şifren değişmeyecektir.");
        String text = """
                Şifreni mi unuttun?

                Hesabın için bir şifre sıfırlama talebi aldık.
                Aşağıdaki bağlantıyı açarak yeni şifreni belirleyebilirsin.

                Şifremi sıfırla:
                %s

                Bu bağlantı 15 dakika boyunca geçerlidir.

                Bu talebi sen oluşturmadıysan herhangi bir işlem yapmana gerek yok. Şifren değişmeyecektir.

                ask • fsk.codes
                """.formatted(link);
        return new EmailMessage(recipient, RESET_SUBJECT, html, text);
    }

    private String render(String heading, String body, String button, String link, String validity, String notice) {
        String safeLink = HtmlUtils.htmlEscape(link);
        return """
                <!doctype html>
                <html lang="tr">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <meta name="color-scheme" content="light dark">
                  <meta name="supported-color-schemes" content="light dark">
                  <title>%1$s</title>
                  <style>
                    @media (prefers-color-scheme: dark) {
                      .ask-bg { background-color: #121110 !important; }
                      .ask-card { background-color: #1c1a18 !important; border-color: #302c28 !important; }
                      .ask-text { color: #f3eee7 !important; }
                      .ask-muted { color: #aea59b !important; }
                      .ask-link { color: #ff745c !important; }
                    }
                    @media only screen and (max-width: 620px) {
                      .ask-pad { padding: 28px 20px !important; }
                    }
                  </style>
                </head>
                <body class="ask-bg" style="margin:0;padding:0;background-color:#f4efe7;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" class="ask-bg" style="background-color:#f4efe7;">
                    <tr>
                      <td align="center" style="padding:32px 12px;">
                        <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" class="ask-card" style="max-width:600px;background-color:#fbf7f1;border:1px solid #e3dacd;border-radius:24px;">
                          <tr>
                            <td class="ask-pad" style="padding:40px 40px 32px 40px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;">
                              <table role="presentation" cellpadding="0" cellspacing="0" border="0">
                                <tr>
                                  <td align="center" width="48" height="48" style="width:48px;height:48px;background-color:#d94f38;border-radius:14px;color:#ffffff;font-family:Georgia,'Times New Roman',serif;font-size:28px;font-weight:bold;">?</td>
                                  <td class="ask-text" style="padding-left:12px;font-family:Georgia,'Times New Roman',serif;font-size:26px;font-weight:bold;color:#1e1a17;">ask</td>
                                </tr>
                              </table>
                              <h1 class="ask-text" style="margin:32px 0 16px 0;font-family:Georgia,'Times New Roman',serif;font-size:30px;line-height:1.25;color:#1e1a17;">%1$s</h1>
                              <p class="ask-text" style="margin:0 0 28px 0;font-size:16px;line-height:1.6;color:#1e1a17;">%2$s</p>
                              <table role="presentation" cellpadding="0" cellspacing="0" border="0">
                                <tr>
                                  <td align="center" bgcolor="#d94f38" style="border-radius:999px;background-color:#d94f38;">
                                    <a href="%4$s" target="_blank" rel="noopener noreferrer" style="display:inline-block;padding:14px 28px;font-size:16px;font-weight:600;line-height:1.2;color:#ffffff;text-decoration:none;border-radius:999px;">%3$s</a>
                                  </td>
                                </tr>
                              </table>
                              <p class="ask-muted" style="margin:28px 0 0 0;font-size:14px;line-height:1.6;color:#6b625a;">Buton çalışmazsa bu bağlantıyı tarayıcına yapıştırabilirsin:</p>
                              <p style="margin:6px 0 0 0;font-size:13px;line-height:1.6;word-break:break-all;"><a class="ask-link" href="%4$s" style="color:#b23a26;">%4$s</a></p>
                              <p class="ask-muted" style="margin:28px 0 0 0;font-size:14px;line-height:1.6;color:#6b625a;">%5$s</p>
                              <p class="ask-muted" style="margin:12px 0 0 0;font-size:14px;line-height:1.6;color:#6b625a;">%6$s</p>
                            </td>
                          </tr>
                          <tr>
                            <td align="center" style="padding:18px 24px;border-top:1px solid #e3dacd;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;font-size:13px;color:#6b625a;" class="ask-muted">ask • fsk.codes</td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(
                HtmlUtils.htmlEscape(heading),
                HtmlUtils.htmlEscape(body),
                HtmlUtils.htmlEscape(button),
                safeLink,
                HtmlUtils.htmlEscape(validity),
                HtmlUtils.htmlEscape(notice));
    }
}
