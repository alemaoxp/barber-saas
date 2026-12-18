package com.barbersaas.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "admin.auth")
public class AdminAuthProperties {
    private int sessionDurationDays = 30;
    private String devEmail;
    private String devPassword;
    private String devName = "Jhow";
    private final LoginRateLimit rateLimit = new LoginRateLimit();

    public int getSessionDurationDays() { return sessionDurationDays; }
    public void setSessionDurationDays(int sessionDurationDays) { this.sessionDurationDays = sessionDurationDays; }
    public String getDevEmail() { return devEmail; }
    public void setDevEmail(String devEmail) { this.devEmail = devEmail; }
    public String getDevPassword() { return devPassword; }
    public void setDevPassword(String devPassword) { this.devPassword = devPassword; }
    public String getDevName() { return devName; }
    public void setDevName(String devName) { this.devName = devName; }
    public LoginRateLimit getRateLimit() { return rateLimit; }

    public static class LoginRateLimit {
        private int ipMaxAttempts = 10;
        private int windowMinutes = 15;
        private int pairFailureThreshold = 5;
        private int initialCooldownSeconds = 30;
        private int maxCooldownSeconds = 900;
        private String hmacSecret;

        public int getIpMaxAttempts() { return ipMaxAttempts; }
        public void setIpMaxAttempts(int ipMaxAttempts) { this.ipMaxAttempts = ipMaxAttempts; }
        public int getWindowMinutes() { return windowMinutes; }
        public void setWindowMinutes(int windowMinutes) { this.windowMinutes = windowMinutes; }
        public int getPairFailureThreshold() { return pairFailureThreshold; }
        public void setPairFailureThreshold(int pairFailureThreshold) {
            this.pairFailureThreshold = pairFailureThreshold;
        }
        public int getInitialCooldownSeconds() { return initialCooldownSeconds; }
        public void setInitialCooldownSeconds(int initialCooldownSeconds) {
            this.initialCooldownSeconds = initialCooldownSeconds;
        }
        public int getMaxCooldownSeconds() { return maxCooldownSeconds; }
        public void setMaxCooldownSeconds(int maxCooldownSeconds) { this.maxCooldownSeconds = maxCooldownSeconds; }
        public String getHmacSecret() { return hmacSecret; }
        public void setHmacSecret(String hmacSecret) { this.hmacSecret = hmacSecret; }
    }
}
