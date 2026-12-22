package com.lendbridge.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI lendBridgeOpenApi() {
        String description = """
                **LendBridge** is an API-first Financial Records & Account Management System.

                It records two completely independent financial relationships:
                1. Funds received by the organization from **Funds Providers** (amounts returned to providers are *provider payments*).
                2. Funds disbursed by the organization to **Funds Recipients** (amounts received from recipients are *recipient payments*).

                LendBridge never moves money, never holds money and never matches providers with recipients.
                All financial calculations (EMI, schedules, allocations, balances) are performed exclusively by this API.

                ### Authentication
                * **Web client (cookies):** `POST /api/v1/auth/login` with header `X-Client-Platform: web` (default) sets HttpOnly cookies
                  `lb_access` (JWT, 15 min) and `lb_refresh` (opaque rotating refresh token) plus a readable `lb_csrf` cookie.
                  Every state-changing request authenticated by cookie must echo the `lb_csrf` value in the `X-CSRF-Token` header.
                * **Mobile / API clients (tokens):** send `X-Client-Platform: mobile` on login/refresh. Tokens are returned in the JSON body
                  and must be sent as `Authorization: Bearer <accessToken>`. Refresh with `POST /api/v1/auth/refresh` and `{ "refreshToken": "..." }`.

                ### Roles
                * `ADMIN` - manages users, invitations, KYC, financial records, payments, reports and settings (`/api/v1/admin/**`).
                * `FUNDS_PROVIDER` - reads only their own provider ledger (`/api/v1/provider/**`).
                * `FUNDS_RECIPIENT` - reads only their own recipient ledger (`/api/v1/recipient/**`).

                ### Errors
                All errors share one envelope: `timestamp, status, errorCode, message, fieldErrors[], requestId, path`.
                Send `X-Request-Id` to correlate requests with server logs.

                ### Pagination, filtering, sorting
                List endpoints accept `page` (0-based), `size` (1-100) and `sort=field,asc|desc` and return
                `{ content, page, size, totalElements, totalPages }`.

                ### Financial rules (summary)
                * Calculation method: `REDUCING_BALANCE` only. `EMI = P*r*(1+r)^n / ((1+r)^n - 1)`, `r = annualRate/12/100`, money rounded HALF_UP to 2 decimals.
                * Only `DRAFT` records can be edited/cancelled. Posting a draft generates the due schedule and makes terms immutable.
                * Payments are allocated to the earliest unpaid installments first. Overpayment is rejected.
                * Posted payments are never edited or deleted; they can only be reversed with a reason, which restores the schedule.
                """;

        return new OpenAPI()
                .info(new Info()
                        .title("LendBridge API")
                        .version("1.0.0")
                        .description(description)
                        .contact(new Contact().name("LendBridge Platform Team").email("support@lendbridge.local"))
                        .license(new License().name("Proprietary")))
                .servers(List.of(new Server().url("/").description("Current host")))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Mobile / API clients: Authorization: Bearer <accessToken>"))
                        .addSecuritySchemes("cookieAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("lb_access")
                                .description("Web client: HttpOnly access cookie set by POST /api/v1/auth/login. "
                                        + "State-changing requests must also send the X-CSRF-Token header.")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                .addSecurityItem(new SecurityRequirement().addList("cookieAuth"));
    }
}
