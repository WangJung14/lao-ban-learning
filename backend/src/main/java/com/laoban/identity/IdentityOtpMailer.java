package com.laoban.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.*;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.slf4j.LoggerFactory;

@Component
@Profile("local | test")
@ConditionalOnProperty(name="identity.enabled",havingValue="true")
public class IdentityOtpMailer {
    private final JavaMailSender mail;
    private final String from;
    public IdentityOtpMailer(JavaMailSender mail,@Value("${identity.mail-from}") String from){this.mail=mail;this.from=from;}
    public void send(RegistrationService.Delivery delivery,String purpose){
        SimpleMailMessage message=new SimpleMailMessage();
        message.setFrom(from);message.setTo(delivery.email());message.setSubject("Lao Ban Learning - "+purpose);
        message.setText("Ma OTP: "+delivery.otp()+". Het han sau 5 phut.");
        try{mail.send(message);}catch(MailException failure){
            LoggerFactory.getLogger(IdentityOtpMailer.class).warn("OTP email delivery failed");
        }
    }
}
