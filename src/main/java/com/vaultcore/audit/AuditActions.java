package com.vaultcore.audit;

/** Names of the sensitive actions we record. Never put passwords or tokens in an audit entry. */
public final class AuditActions {

    public static final String REGISTER = "REGISTER";
    public static final String LOGIN_SUCCESS = "LOGIN_SUCCESS";
    public static final String LOGIN_FAILURE = "LOGIN_FAILURE";
    public static final String LOGOUT = "LOGOUT";
    public static final String TOKEN_REUSE_DETECTED = "TOKEN_REUSE_DETECTED";
    public static final String ACCOUNT_CREATED = "ACCOUNT_CREATED";
    public static final String DEPOSIT = "DEPOSIT";
    public static final String TRANSFER_COMPLETED = "TRANSFER_COMPLETED";
    public static final String RATE_LIMITED = "RATE_LIMITED";

    private AuditActions() {
    }
}
