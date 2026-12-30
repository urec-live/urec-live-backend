# UREC Live Backend

## Local development with Docker (default)

From the backend repository root, create a file named `.env.dev` with your own credentials. Generate each value separately with `openssl rand -hex 64` or an equivalent random generator.

```dotenv
UREC_DEV_DB_PASSWORD=<random value>
UREC_DEV_JWT_SECRET=<different random value>
```

Keep the file for subsequent runs. Add `UREC_DEV_GOOGLE_CLIENT_ID` if you need Google sign-in.

For the full stack, clone the backend, member app, and admin repos as sibling directories named `urec-live-backend`, `urec-live-app`, and `urec-live-admin`. Run this from the backend repo.

```sh
docker compose --env-file .env.dev -f compose.dev.yaml up -d --build
```
```sh
wsl docker compose --env-file .env.dev -f compose.dev.yaml up -d --build
wsl docker compose --env-file .env.dev -f compose.dev.yaml ps
```

The API is available at `http://localhost:11080`. Check startup at `http://localhost:11080/api/auth/test`. The `urec-live-dev` project initializes its own Postgres database and keeps it in the `urec-live-dev_postgres-data` volume. For native Expo testing, set `EXPO_PUBLIC_BACKEND_ORIGIN` to `http://localhost:11080` on the iOS simulator or `http://10.0.2.2:11080` on the Android emulator.

For native development, start Metro from the member app repository and use the simulator or device. The optional admin container is available on `http://localhost:11082`.

With only the backend repo cloned, start the API and Postgres by targeting the `backend` service.

```sh
docker compose --env-file .env.dev -f compose.dev.yaml up -d --build backend
```

For routine native development, run `bash scripts/run-local-dev.sh`. This starts only PostgreSQL and the API, builds the current checkout, and checks API readiness. Do not fall back to H2 when Docker is unavailable. H2 remains available for isolated automated tests and explicitly requested disposable previews.

Import the authored exercise catalog into the local Docker database after startup:

```sh
python3 scripts/import-local-catalog.py /path/to/urec-exercise-catalog.json
```

You can use the member app's bundled `assets/catalog/urec-exercise-catalog.json`. The import is transactional and repeatable, preserves matched exercise IDs and account data, and stops on duplicate canonical names or catalog ID collisions. Ambiguous alias matches create a separate canonical exercise. New exercises use equipment type `OTHER` pending classification. Restarting containers preserves the database volume; do not use `down -v` for routine development.
