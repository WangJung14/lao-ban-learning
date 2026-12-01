package com.laoban.identity.application.model;
import com.laoban.identity.domain.OtpPurpose;
public record OtpDelivery(String email, String otp, OtpPurpose purpose) {}
