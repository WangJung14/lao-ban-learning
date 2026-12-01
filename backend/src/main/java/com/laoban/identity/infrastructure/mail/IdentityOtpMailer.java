package com.laoban.identity.infrastructure.mail;
import com.laoban.identity.application.model.OtpDelivery;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.*;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.event.TransactionPhase;
import org.slf4j.LoggerFactory;
@Component
@org.springframework.context.annotation.Profile("local | test")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="identity.enabled", havingValue="true")
public class IdentityOtpMailer {
    private final JavaMailSender mail;
    private final String from;
    public IdentityOtpMailer(JavaMailSender mail, @Value("${identity.mail-from}") String from) {
        this.mail = mail;
        this.from = from;
    }
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(OtpDelivery delivery) {
        String subject = switch(delivery.purpose()) {
            case EMAIL_VERIFICATION -> "Xac minh email";
            case PASSWORD_RESET -> "Dat lai mat khau";
            case PASSWORD_CHANGE -> "Doi mat khau";
            case ACCOUNT_DELETION -> "Xac nhan xoa tai khoan";
        };
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(delivery.email());
        message.setSubject("Lao Ban Learning - " + subject);
        message.setText("Ma OTP: " + delivery.otp() + ". Het han sau 5 phut.");
        try { mail.send(message); }
        catch (MailException failure) { LoggerFactory.getLogger(IdentityOtpMailer.class).warn("OTP email delivery failed"); }
    }
}
