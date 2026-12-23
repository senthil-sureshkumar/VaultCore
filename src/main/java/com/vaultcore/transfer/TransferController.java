package com.vaultcore.transfer;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.vaultcore.auth.AuthenticatedUser;
import com.vaultcore.transfer.dto.TransferOutcome;
import com.vaultcore.transfer.dto.TransferRequest;
import com.vaultcore.transfer.dto.TransferResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transfers")
@Tag(name = "Transfers", description = "Move money between accounts, safely and exactly once")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    /**
     * The caller always comes from the verified JWT. The Idempotency-Key header is mandatory:
     * a client that retries after a timeout reuses the same key and can never move money twice.
     */
    @Operation(
            summary = "Move money from one of my accounts to another account",
            description = "Both accounts must be ACTIVE and hold the same currency. The Idempotency-Key header is required: "
                    + "sending the same key again returns the original transfer (200) and never moves money twice. "
                    + "Reusing a key with a different body is rejected (422). Limited per user (429 with Retry-After).")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Transfer completed"),
            @ApiResponse(responseCode = "200", description = "This Idempotency-Key was already used: the original transfer is returned"),
            @ApiResponse(responseCode = "400", description = "Missing Idempotency-Key or invalid body", content = @Content),
            @ApiResponse(responseCode = "404", description = "Source is not your account, or an account does not exist", content = @Content),
            @ApiResponse(responseCode = "409", description = "Another request with the same key is still in progress; retry shortly", content = @Content),
            @ApiResponse(responseCode = "422", description = "Insufficient funds, currency mismatch, inactive account, or key reused with a different request", content = @Content),
            @ApiResponse(responseCode = "429", description = "Too many transfers; see the Retry-After header", content = @Content)})
    @PostMapping
    public ResponseEntity<TransferResponse> transfer(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Parameter(description = "A unique value (a UUID is ideal) per intended transfer. Reuse it when retrying.", required = true)
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        TransferOutcome outcome = transferService.transfer(user.userId(), idempotencyKey, request);
        HttpStatus status = outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(outcome.transfer());
    }
}
