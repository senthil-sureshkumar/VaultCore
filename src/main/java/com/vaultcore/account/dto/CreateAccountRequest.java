package com.vaultcore.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record CreateAccountRequest(
        @NotBlank @Pattern(regexp = "INR|USD|EUR", message = "must be one of INR, USD, EUR") String currency) {
}
