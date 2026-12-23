package com.vaultcore.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Describes the API for Swagger UI (/swagger-ui.html) and the raw spec (/v3/api-docs).
 * Every endpoint is marked "needs a bearer token" by default; the open ones (register, login, health) opt out
 * with @SecurityRequirements, so the padlock in the UI only shows where it is true.
 */
@Configuration
public class OpenApiConfig {

    static final String BEARER = "bearerAuth";

    @Bean
    OpenAPI vaultCoreOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("VaultCore API")
                        .version("1.0")
                        .description("""
                                A digital banking backend: accounts, a double-entry ledger and exactly-once transfers.

                                **Try it:** call `POST /api/auth/login`, copy the `accessToken`, press **Authorize** and paste it.
                                Amounts are integers in minor units (paise or cents): `25000` means 250.00.
                                Errors share one shape: `{status, error, message, timestamp, fieldErrors?}`. Stack traces are never returned.
                                """))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Access token from /api/auth/login (valid 15 minutes)")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
