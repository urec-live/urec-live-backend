# Native Apple and Google sign-in

The member app exchanges provider ID tokens for the same UREC access/refresh session used by password login. No Firebase dependency is required.

## Server configuration

Set the variables in `.env.example` in the backend runtime. Spring reads environment variables, not shell `.env` files automatically. Keep the Apple `.p8` on a protected server-mounted path, never in Git or the app bundle. `APPLE_TOKEN_ENCRYPTION_PASSWORD` and `APPLE_TOKEN_ENCRYPTION_SALT` encrypt stored Apple refresh tokens with Spring Security's AES-GCM text encryptor. Keep these stable for a database: losing them prevents revocation of previously stored Apple tokens. Back them up with deployment secrets.

Apply `migrations/20261222_native_apple_auth.sql` to the intended PostgreSQL environment before deployment. Local H2 previews can use Hibernate schema updates. No shared database migration is executed by this change.

Endpoints:

- `POST /api/auth/apple/challenge`: returns a five-minute nonce.
- `POST /api/auth/apple`: `{ idToken, authorizationCode, nonce }`. The nonce must be echoed in Apple's signed identity token. The code is exchanged server-side using a short-lived ES256 client secret. Both identity tokens must match. Refresh tokens are encrypted before persistence.
- `POST /api/auth/google`: existing `{ idToken }` exchange; audience is the Web client ID.
- `DELETE /api/auth/account`: revokes stored Apple authorization before removing account data. A failed revocation leaves the account intact for retry.

Apple nonces are bounded, single-use and held in process memory. A server restart invalidates pending sign-ins. Before running multiple backend instances, move this store to a shared atomic TTL store or route the challenge and exchange to the same instance.

Apple uses its stable `sub` identifier, including when later responses omit email. A new Apple identity whose email already belongs to a UREC account is refused with a conflict; use password login for that account. This change does not silently merge those accounts. Google's existing verified-email linking behavior is retained.

## Isolated local preview

For this workstation, provider environment values are in ignored `tmp/native-auth.env`; the private key remains outside the repository. To run with the existing standalone preview helper:

```bash
set -a
source tmp/native-auth.env
set +a
bash scripts/run-local-standalone.sh \
  "--spring.datasource.url=jdbc:h2:file:$PWD/tmp/native-auth-preview;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1" \
  --spring.jpa.hibernate.ddl-auto=update --server.port=18121
```

Do not source a shared-database `.env` when starting this H2 preview. Keep the local provider environment file and the H2 file out of Git.

## Validation

```bash
mvn -Dtest=AppleTokenServiceTest,AppleIdTokenVerifierTest,GoogleIdTokenVerifierTest,AppleAuthApiTest,AccountDeletionApiTest test
```

Tests use H2 and mocked provider boundaries, never real Apple/Google accounts. With an actual signed native app, check a new Apple account (including Hide My Email), repeat Apple login, cancellation, a Google account, password fallback, server unavailable/retry, relaunch session restoration, and deleting a disposable Apple account. Verify Apple no longer lists the deleted app authorization. Do not delete a real member account for testing.

For production, use secret-managed copies of the Apple key/encryption values; production deployment and shared migrations require separate authorization.
