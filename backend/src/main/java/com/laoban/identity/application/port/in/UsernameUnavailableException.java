package com.laoban.identity.application.port.in;

public class UsernameUnavailableException extends RuntimeException {
    public UsernameUnavailableException() {
        super("Username unavailable");
    }
}
