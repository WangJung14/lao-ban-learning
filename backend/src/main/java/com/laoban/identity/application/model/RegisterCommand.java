package com.laoban.identity.application.model;

public record RegisterCommand(String username, String email, String password, String fullName) {}
