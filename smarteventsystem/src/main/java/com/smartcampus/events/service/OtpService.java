package com.smartcampus.events.service;

import com.twilio.Twilio;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class OtpService {

    @Value("${twilio.account.sid}")
    private String accountSid;

    @Value("${twilio.auth.token}")
    private String authToken;

    @Value("${twilio.phone.number}")
    private String twilioPhoneNumber;

    // Stores phone -> OtpDetails
    private final Map<String, OtpDetails> otpStorage = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        if (accountSid != null && !accountSid.isEmpty() && !accountSid.contains("YOUR_TWILIO")) {
            Twilio.init(accountSid, authToken);
        }
    }

    public void sendOtp(String phone) {
        String otp = generateOtp(phone);

        // Format phone number to E.164 format (+91XXXXXXXXXX)
        String formattedPhone = phone;
        if (!phone.startsWith("+")) {
            if (phone.length() == 10) {
                formattedPhone = "+91" + phone;
            } else {
                formattedPhone = "+" + phone;
            }
        }

        // Only send if Twilio is actually configured to avoid application crash during
        // demo
        if (accountSid != null && !accountSid.isEmpty() && !accountSid.contains("YOUR_TWILIO")) {
            Message.creator(
                    new PhoneNumber(formattedPhone),
                    new PhoneNumber(twilioPhoneNumber),
                    "Your Smart Campus OTP is: " + otp).create();
        } else {
            // For local testing without valid credentials, print to console
            System.out.println("==================================================");
            System.out.println("DEV MODE: OTP for " + formattedPhone + " is " + otp);
            System.out.println("==================================================");
        }
    }

    private String generateOtp(String phone) {
        Random random = new Random();
        int otpValue = 100000 + random.nextInt(900000); // 6-digit OTP
        String otp = String.valueOf(otpValue);

        OtpDetails details = new OtpDetails(otp, LocalDateTime.now().plusMinutes(5), 0);
        otpStorage.put(phone, details);

        return otp;
    }

    public boolean verifyOtp(String phone, String otp) {
        OtpDetails details = otpStorage.get(phone);

        if (details == null) {
            return false;
        }

        if (LocalDateTime.now().isAfter(details.expiryTime)) {
            otpStorage.remove(phone);
            return false; // Expired
        }

        if (details.retryCount >= 3) {
            otpStorage.remove(phone);
            return false; // Max retries exceeded
        }

        if (details.otp.equals(otp)) {
            otpStorage.remove(phone);
            return true; // Success
        } else {
            details.retryCount++;
            return false; // Incorrect OTP
        }
    }

    private static class OtpDetails {
        String otp;
        LocalDateTime expiryTime;
        int retryCount;

        public OtpDetails(String otp, LocalDateTime expiryTime, int retryCount) {
            this.otp = otp;
            this.expiryTime = expiryTime;
            this.retryCount = retryCount;
        }
    }
}
