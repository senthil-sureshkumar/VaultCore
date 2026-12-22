package com.vaultcore.transfer.dto;

/**
 * What the service hands back to the controller.
 * replayed = false: this call moved the money (HTTP 201).
 * replayed = true:  same Idempotency-Key and same request seen before, original result returned (HTTP 200).
 */
public record TransferOutcome(TransferResponse transfer, boolean replayed) {
}
