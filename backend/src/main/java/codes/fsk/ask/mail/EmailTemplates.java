package codes.fsk.ask.mail;

import codes.fsk.ask.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
@RequiredArgsConstructor
public class EmailTemplates {

    public static final String VERIFICATION_SUBJECT = "E-posta adresini doğrula | ask";
    public static final String RESET_SUBJECT = "Şifreni sıfırla | ask";

    private final AppProperties properties;

    public EmailMessage verification(String recipient, String link) {
        String safeLink = HtmlUtils.htmlEscape(link);
        String logoUrl = HtmlUtils.htmlEscape(properties.baseUrl() + "/ask-email-logo.png");
        String siteUrl = HtmlUtils.htmlEscape(properties.baseUrl());
        String html = """
                <!doctype html>
                <html lang="tr">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <meta name="x-apple-disable-message-reformatting">
                  <meta name="color-scheme" content="light">
                  <meta name="supported-color-schemes" content="light">
                  <title>E-posta adresini doğrula | ask</title>
                  <style>
                    @media only screen and (max-width: 620px) {
                      .ask-pad { padding: 32px 22px 28px 22px !important; }
                      .ask-outer { padding: 20px 10px !important; }
                      .ask-title { font-size: 26px !important; }
                    }
                  </style>
                </head>
                <body style="margin:0;padding:0;width:100%%;background-color:#f3f4f6;-webkit-text-size-adjust:100%%;-ms-text-size-adjust:100%%;">
                  <div style="display:none;max-height:0;overflow:hidden;mso-hide:all;font-size:1px;line-height:1px;color:#f3f4f6;opacity:0;">ask hesabını kullanmaya başlamak için e-posta adresini doğrula.</div>
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" bgcolor="#f3f4f6" style="width:100%%;background-color:#f3f4f6;">
                    <tr>
                      <td class="ask-outer" align="center" style="padding:40px 16px;">
                        <!--[if mso]>
                        <table role="presentation" width="560" cellpadding="0" cellspacing="0" border="0" align="center"><tr><td>
                        <![endif]-->
                        <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" bgcolor="#ffffff" style="width:100%%;max-width:560px;background-color:#ffffff;border:1px solid #e5e7eb;border-radius:20px;">
                          <tr>
                            <td class="ask-pad" align="center" style="padding:44px 44px 36px 44px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;">
                              <table role="presentation" cellpadding="0" cellspacing="0" border="0" align="center" style="margin:0 auto;">
                                <tr>
                                  <td align="center" style="padding:0;">
                                    <img src="%2$s" width="64" height="64" alt="ask" style="display:block;width:64px;height:64px;border:0;outline:none;text-decoration:none;-ms-interpolation-mode:bicubic;">
                                  </td>
                                </tr>
                              </table>
                              <p style="margin:14px 0 0 0;font-family:Georgia,'Times New Roman',serif;font-size:24px;line-height:1.2;font-weight:bold;color:#1e1a17;text-align:center;">ask</p>
                              <h1 class="ask-title" style="margin:32px 0 14px 0;font-family:Georgia,'Times New Roman',serif;font-size:30px;line-height:1.25;font-weight:bold;color:#1e1a17;text-align:center;">Aramıza hoş geldin!</h1>
                              <p style="margin:0 0 30px 0;font-size:16px;line-height:1.65;color:#4b5563;text-align:center;">ask hesabını kullanmaya başlamak için e-posta adresini doğrulaman yeterli.</p>
                              <table role="presentation" cellpadding="0" cellspacing="0" border="0" align="center" style="margin:0 auto;">
                                <tr>
                                  <td align="center" bgcolor="#d94f38" style="border-radius:12px;background-color:#d94f38;mso-padding-alt:16px 32px;">
                                    <a href="%1$s" target="_blank" rel="noopener noreferrer" style="display:inline-block;padding:16px 32px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;font-size:16px;font-weight:700;line-height:1.2;color:#ffffff;text-decoration:none;border-radius:12px;background-color:#d94f38;">E-posta adresimi doğrula</a>
                                  </td>
                                </tr>
                              </table>
                              <p style="margin:30px 0 0 0;font-size:14px;line-height:1.6;color:#6b7280;text-align:center;">Buton çalışmazsa bu bağlantıyı tarayıcına yapıştırabilirsin:</p>
                              <p style="margin:8px 0 0 0;padding:12px 14px;background-color:#f9fafb;border:1px solid #e5e7eb;border-radius:10px;font-size:13px;line-height:1.6;word-break:break-all;text-align:left;"><a href="%1$s" target="_blank" rel="noopener noreferrer" style="color:#b23a26;text-decoration:underline;">%1$s</a></p>
                              <p style="margin:26px 0 0 0;font-size:14px;line-height:1.6;color:#4b5563;text-align:center;">Bu bağlantı 24 saat boyunca geçerlidir.</p>
                              <p style="margin:10px 0 0 0;font-size:13px;line-height:1.6;color:#6b7280;text-align:center;">Eğer bu hesabı sen oluşturmadıysan bu e-postayı dikkate almayabilirsin.</p>
                            </td>
                          </tr>
                          <tr>
                            <td align="center" style="padding:20px 24px;border-top:1px solid #e5e7eb;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;font-size:13px;line-height:1.5;color:#6b7280;">
                              <a href="%3$s" target="_blank" rel="noopener noreferrer" style="color:#6b7280;text-decoration:none;">ask.fsk.codes</a>
                            </td>
                          </tr>
                        </table>
                        <!--[if mso]>
                        </td></tr></table>
                        <![endif]-->
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(safeLink, logoUrl, siteUrl);
        String text = """
                Aramıza hoş geldin!

                ask hesabını kullanmaya başlamak için e-posta adresini doğrulaman yeterli.

                E-posta adresimi doğrula:
                %s

                Bu bağlantı 24 saat boyunca geçerlidir.

                Eğer bu hesabı sen oluşturmadıysan bu e-postayı dikkate almayabilirsin.

                ask.fsk.codes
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

    public EmailMessage dailyReport(String recipient, String day, String details) {
        String subject = "Günlük e-posta özeti: " + day + " | ask";
        String heading = "Günlük e-posta özeti";
        String intro = day + " (UTC) gününe ait e-posta gönderim özeti aşağıdadır.";
        return notification(recipient, subject, heading, intro, details);
    }

    public EmailMessage quotaWarning(String recipient, String details) {
        String subject = "Brevo günlük e-posta hakkı azalıyor | ask";
        String heading = "Günlük e-posta hakkı azalıyor";
        String intro = "Brevo ücretsiz planındaki günlük gönderim hakkının kalan kısmı uyarı eşiğine ulaştı. Gerekirse planı yükseltebilirsin.";
        return notification(recipient, subject, heading, intro, details);
    }

    private EmailMessage notification(String recipient, String subject, String heading, String intro, String details) {
        StringBuilder htmlDetails = new StringBuilder();
        for (String line : details.split("\n")) {
            htmlDetails.append("<p class=\"ask-text\" style=\"margin:0 0 10px 0;font-size:16px;line-height:1.6;color:#1e1a17;\">")
                    .append(HtmlUtils.htmlEscape(line))
                    .append("</p>");
        }
        String html = """
                <!doctype html>
                <html lang="tr">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>%1$s</title>
                </head>
                <body style="margin:0;padding:0;background-color:#f4efe7;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="background-color:#f4efe7;">
                    <tr>
                      <td align="center" style="padding:32px 12px;">
                        <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px;background-color:#fbf7f1;border:1px solid #e3dacd;border-radius:24px;">
                          <tr>
                            <td style="padding:40px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;">
                              <p style="margin:0 0 24px 0;font-family:Georgia,'Times New Roman',serif;font-size:26px;font-weight:bold;color:#1e1a17;">ask</p>
                              <h1 style="margin:0 0 16px 0;font-family:Georgia,'Times New Roman',serif;font-size:30px;line-height:1.25;color:#1e1a17;">%1$s</h1>
                              <p style="margin:0 0 24px 0;font-size:16px;line-height:1.6;color:#1e1a17;">%2$s</p>
                              %3$s
                            </td>
                          </tr>
                          <tr>
                            <td align="center" style="padding:18px 24px;border-top:1px solid #e3dacd;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;font-size:13px;color:#6b625a;">ask • fsk.codes</td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(heading), HtmlUtils.htmlEscape(intro), htmlDetails);
        String text = heading + "\n\n" + intro + "\n\n" + details + "\n\nask • fsk.codes\n";
        return new EmailMessage(recipient, subject, html, text);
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
