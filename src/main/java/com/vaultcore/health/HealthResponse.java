package com.vaultcore.health;

public record HealthResponse(String status, String database, String redis) {
}
