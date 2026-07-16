package com.jonbrix.inventory.shared.mail;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String mailUsername;

    @Value("${app.mail.from-name}")
    private String fromName;

    @Async
    public void sendTemporaryPasswordEmail(
            String toEmail,
            String fullName,
            String employeeCode,
            String username,
            String roleName,
            String temporaryPassword
    ) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    false,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(new InternetAddress(mailUsername, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(toEmail);
            helper.setSubject("Your Jonbrix Inventory Account & Temporary Password");

            String safeName = HtmlUtils.htmlEscape(fullName);
            String safeCode = HtmlUtils.htmlEscape(employeeCode);
            String safeUsername = HtmlUtils.htmlEscape(username);
            String safeRole = HtmlUtils.htmlEscape(roleName);
            String safePassword = HtmlUtils.htmlEscape(temporaryPassword);

            String html = """
                    <div style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Arial, sans-serif; max-width: 560px; margin: 0 auto; padding: 24px; color: #18181b;">
                      <div style="border: 1px solid #e4e4e7; border-radius: 12px; overflow: hidden; background: #ffffff;">
                        <div style="background: #09090b; padding: 20px 24px; color: #ffffff;">
                          <h2 style="margin: 0; font-size: 18px; letter-spacing: 0.08em;">JONBRIX</h2>
                          <p style="margin: 4px 0 0; font-size: 12px; color: #a1a1aa;">Motorcycle Parts &amp; Accessories — Sales &amp; Inventory System</p>
                        </div>
                        <div style="padding: 24px;">
                          <p style="margin: 0 0 12px; font-size: 14px;">Hello <strong>%s</strong>,</p>
                          <p style="margin: 0 0 18px; font-size: 14px; color: #52525b; line-height: 1.5;">
                            Your Jonbrix Inventory account has been created. Use the credentials below to sign in for the first time:
                          </p>
                          <table style="width: 100%%; border-collapse: collapse; margin-bottom: 18px; font-size: 13px;">
                            <tr>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; background: #fafafa; color: #52525b; width: 40%%;">Employee ID</td>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; font-weight: 600;">%s</td>
                            </tr>
                            <tr>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; background: #fafafa; color: #52525b;">Username</td>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; font-weight: 600;">%s</td>
                            </tr>
                            <tr>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; background: #fafafa; color: #52525b;">Role</td>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; font-weight: 600;">%s</td>
                            </tr>
                            <tr>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; background: #fafafa; color: #52525b;">Temporary Password</td>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; font-family: monospace; font-size: 15px; font-weight: 700; letter-spacing: 0.04em; color: #18181b;">%s</td>
                            </tr>
                          </table>
                          <p style="margin: 0; font-size: 13px; color: #52525b; line-height: 1.5;">
                            For your security, you will be prompted to create a new password immediately after signing in.
                          </p>
                        </div>
                      </div>
                    </div>
                    """.formatted(safeName, safeCode, safeUsername, safeRole, safePassword);

            helper.setText(html, true);
            mailSender.send(message);
            log.info("Sent temporary password email to {}", toEmail);
        } catch (Exception ex) {
            log.error("Failed to send temporary password email to {}: {}", toEmail, ex.getMessage(), ex);
        }
    }

    @Async
    public void sendPasswordResetEmail(
            String toEmail,
            String fullName,
            String employeeCode,
            String username,
            String temporaryPassword
    ) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    false,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(new InternetAddress(mailUsername, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(toEmail);
            helper.setSubject("Your Jonbrix Inventory Password Has Been Reset");

            String safeName = HtmlUtils.htmlEscape(fullName);
            String safeCode = HtmlUtils.htmlEscape(employeeCode);
            String safeUsername = HtmlUtils.htmlEscape(username);
            String safePassword = HtmlUtils.htmlEscape(temporaryPassword);

            String html = """
                    <div style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Arial, sans-serif; max-width: 560px; margin: 0 auto; padding: 24px; color: #18181b;">
                      <div style="border: 1px solid #e4e4e7; border-radius: 12px; overflow: hidden; background: #ffffff;">
                        <div style="background: #09090b; padding: 20px 24px; color: #ffffff;">
                          <h2 style="margin: 0; font-size: 18px; letter-spacing: 0.08em;">JONBRIX</h2>
                          <p style="margin: 4px 0 0; font-size: 12px; color: #a1a1aa;">Motorcycle Parts &amp; Accessories — Sales &amp; Inventory System</p>
                        </div>
                        <div style="padding: 24px;">
                          <p style="margin: 0 0 12px; font-size: 14px;">Hello <strong>%s</strong>,</p>
                          <p style="margin: 0 0 18px; font-size: 14px; color: #52525b; line-height: 1.5;">
                            An administrator has reset your Jonbrix Inventory password. Use the temporary password below to sign in:
                          </p>
                          <table style="width: 100%%; border-collapse: collapse; margin-bottom: 18px; font-size: 13px;">
                            <tr>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; background: #fafafa; color: #52525b; width: 40%%;">Employee ID</td>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; font-weight: 600;">%s</td>
                            </tr>
                            <tr>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; background: #fafafa; color: #52525b;">Username</td>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; font-weight: 600;">%s</td>
                            </tr>
                            <tr>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; background: #fafafa; color: #52525b;">New Temporary Password</td>
                              <td style="padding: 8px 12px; border: 1px solid #e4e4e7; font-family: monospace; font-size: 15px; font-weight: 700; letter-spacing: 0.04em; color: #18181b;">%s</td>
                            </tr>
                          </table>
                          <p style="margin: 0; font-size: 13px; color: #52525b; line-height: 1.5;">
                            You will be required to set a new personal password immediately after signing in.
                          </p>
                        </div>
                      </div>
                    </div>
                    """.formatted(safeName, safeCode, safeUsername, safePassword);

            helper.setText(html, true);
            mailSender.send(message);
            log.info("Sent password reset email to {}", toEmail);
        } catch (Exception ex) {
            log.error("Failed to send password reset email to {}: {}", toEmail, ex.getMessage(), ex);
        }
    }

    @Async
    public void sendPasswordResetCodeEmail(String toEmail, String fullName, String code) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    true,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(new InternetAddress(mailUsername, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(toEmail);
            helper.setSubject("Your Jonbrix Inventory Password Reset Code");

            String safeName = HtmlUtils.htmlEscape(fullName == null ? "" : fullName);
            String safeCode = HtmlUtils.htmlEscape(code);

            String text = "Your JONBRIX password reset code is " + code
                    + ". It expires in 10 minutes. If you did not request this, ignore this email.";

            String html = """
                    <div style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Arial, sans-serif; max-width: 560px; margin: 0 auto; padding: 24px; color: #18181b;">
                      <div style="border: 1px solid #e4e4e7; border-radius: 12px; overflow: hidden; background: #ffffff;">
                        <div style="background: #09090b; padding: 20px 24px; color: #ffffff;">
                          <h2 style="margin: 0; font-size: 18px; letter-spacing: 0.08em;">JONBRIX</h2>
                          <p style="margin: 4px 0 0; font-size: 12px; color: #a1a1aa;">Motorcycle Parts &amp; Accessories — Sales &amp; Inventory System</p>
                        </div>
                        <div style="padding: 24px;">
                          <p style="margin: 0 0 12px; font-size: 14px;">Hello <strong>%s</strong>,</p>
                          <p style="margin: 0 0 18px; font-size: 14px; color: #52525b; line-height: 1.5;">
                            Use the verification code below to reset your password. It expires in 10 minutes.
                          </p>
                          <div style="margin-bottom: 18px; padding: 16px; border: 1px solid #e4e4e7; border-radius: 10px; background: #fafafa; text-align: center;">
                            <span style="font-family: monospace; font-size: 30px; font-weight: 700; letter-spacing: 0.35em; color: #18181b;">%s</span>
                          </div>
                          <p style="margin: 0; font-size: 13px; color: #52525b; line-height: 1.5;">
                            If you did not request this, you can safely ignore this email.
                          </p>
                        </div>
                      </div>
                    </div>
                    """.formatted(safeName, safeCode);

            helper.setText(text, html);
            mailSender.send(message);
            log.info("Sent password reset code email to {}", toEmail);
        } catch (Exception ex) {
            log.error("Failed to send password reset code email to {}: {}", toEmail, ex.getMessage(), ex);
        }
    }
}
