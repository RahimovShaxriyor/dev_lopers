# Chipta — web site

The public web site of Chipta: browse events, choose seats on the hall map, pay and get e-tickets with QR codes.
React 19 + TypeScript + Vite. It talks to the backend only through `/api` (the API gateway).

## Run

**Everything in Docker** (from the repository root):

```bash
docker compose up -d --build --wait
# open http://localhost:3000
```

**Development with hot reload.** The backend runs in Docker, the site runs locally:

```bash
cd frontend
npm install
API_PROXY_TARGET=http://localhost:8080 npm run dev     # http://localhost:5173
```

`API_PROXY_TARGET` is the gateway address. Use `GATEWAY_HOST_PORT` from `.env` if you changed it.

## Checks

```bash
npm run lint        # ESLint: typescript-eslint strict + react-hooks
npm run typecheck   # TypeScript strict
npm test            # Vitest: API client (token refresh), seat rules, money/time formatting, i18n, error texts
npm run build
npm run e2e         # real browser against the running system (needs `docker compose up` and Google Chrome)
node scripts/ui-regression.mjs http://127.0.0.1:5173 # fixture-based responsive, keyboard and WebGL checks
```

`npm run e2e` (`scripts/e2e.mjs`) checks the site in a real browser against the real backend:
- **Purchase:** signs up a new user and buys two tickets: event → seats → sign up → reserve → declined test card
  → successful test card → QR tickets → ticket page after a reload → reserve and cancel (the seat is free again)
  → account → log out. If no event has free seats, it creates one through the API as the administrator
  (`ADMIN_EMAIL` / `ADMIN_PASSWORD` or `IDENTITY_ADMIN_*` in `.env`).
- **Layouts:** home page at 1440 / 768 / 390 px, without WebGL and with reduced motion.
- **Fails on:** console errors (including Content-Security-Policy violations), failed requests, horizontal scrolling.

## How it works

| Topic | Implementation |
|---|---|
| API | `src/api/http.ts` is the only place with `fetch`. Errors are RFC 9457 Problem Details; the UI translates `code`, never shows `detail` (`src/shared/i18n/errorMessage.ts`) |
| Login | Access token in memory only. Refresh token in an **HttpOnly cookie** (`X-Refresh-Mode: cookie`, identity-service): JavaScript never sees it. On 401 the client refreshes once and repeats the call; parallel calls share one refresh. Only a 401 from refresh ends the session (a network error or 429 does not). Several tabs may refresh at the same moment: identity-service allows that within 5 s |
| Session after reload | On start the site calls `/api/auth/refresh` with the cookie, so a returning visitor stays logged in |
| Purchase | One booking per seat (the backend books one seat at a time). Reserving is all-or-nothing: if any seat fails, the others are cancelled. Each booking is paid with its own idempotency key, kept in `sessionStorage`: a reload continues the same purchase and a retried payment never charges twice. If only some seats get paid (decline, expiry, cancel), the paid tickets are always shown and the rest released (`src/shared/booking/useCheckoutFlow.ts`) |
| Hold timer | Counted by the server clock (from the `Date` header). It runs only while waiting for the visitor, never during a payment |
| Payment | Only the test provider of payment-service (`tok_success` / `tok_fail`). The page says so; Payme / Click / Uzum come with stage 4 |
| Confirmation | If payment-service answers `BOOKING_CONFIRMATION_PENDING`, the site waits while the backend confirms by itself (polling, up to 2 minutes) |
| Languages | uz / ru / en (`src/shared/i18n`). TypeScript and tests check that all dictionaries have the same keys and placeholders |
| 3D | Lazy three.js / React Three Fiber concert with performer, animated LED screen, moving lights and crowd. Phones use fewer people, DPR 1 and no shadow maps. Sustained slow rendering falls back to CSS beams. Pause, reduced motion, offscreen and hidden-tab states stop the render loop. |
| Accessibility | Skip link, visible focus, seat buttons with full labels and `aria-pressed`, focus moves to the first invalid field and to the success heading, live regions for messages |

### Production serving (`Dockerfile`, `nginx/default.conf.template`)

- **Image.** Unprivileged nginx serves the build; `/api/` is proxied to `API_UPSTREAM` (default
  `api-gateway:8080`). Same origin, so CORS is not needed and the SameSite=Strict cookie works.
- **Gateway address.** It is resolved again every 10 s (`DNS_RESOLVER`), so a recreated gateway container
  (new IP) does not break the site.
- **Security headers:** a strict `Content-Security-Policy` (scripts only from the site itself), `X-Frame-Options`,
  `nosniff`, `Referrer-Policy`, `Permissions-Policy`.
- **Caching:** `/assets/*` (hashed names) for a year; `index.html` is never cached.
- **Visitor address.** nginx overwrites `X-Forwarded-For` with the visitor's address. The gateway trusts exactly
  one proxy (`RATE_LIMIT_TRUSTED_PROXIES=1`), so rate limits are per visitor, not per nginx.

### Not in this version (backend stage 4)

These need backend support first:
- event categories, cities and images (the site uses generated artwork);
- "my bookings / my tickets" lists (ticket links are shown after payment);
- an idempotency key for creating bookings: if the answer is lost (timeout), the seat may stay held until the
  hold expires;
- real payment providers.
