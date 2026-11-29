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
npm test            # Vitest (+ jsdom, Testing Library): API client (token refresh, generations, DTO guards), checkout flow, login state, seat rules, formatting, i18n, error texts, 3D quality tiers and show clock
npm run build
npm run e2e         # real browser against the running system (needs `docker compose up` and Google Chrome)
```

`npm run e2e` (`scripts/e2e.mjs`) checks the site in a real browser against the real backend:
- **Purchase:** signs up a new user and buys two tickets: event → seats → sign up → reserve → declined test card
  → successful test card → QR tickets → ticket page after a reload → reserve and cancel (the seat is free again)
  → account (my tickets, my bookings, refund, change password) → log out → log in with the new password. If no event has free seats, it creates one through the API as the administrator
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
| Hold timer | Counted by the server clock (from the `Date` header). It runs only while waiting for the visitor, never during a payment. Screen readers hear it at 2 min and 30 s left (polite live region) |
| Checkout safety | Each booking is saved in `sessionStorage` as soon as it exists; a rollback cancel that failed is repeated on the next visit. A reload with a network/5xx/429 error keeps the saved checkout (retry), only 404/403 forget it. Pay and cancel exclude each other (step `cancelling`) |
| Payment states | 201 `PENDING` (provider did not answer) is polled for up to 90 s, then the visitor may retry with the same key. `FAILED` is explained by `failureReason` (card declined / nothing was charged because booking-service, the provider...). `REFUND_PENDING` and `needsAttention` are shown honestly (never "pay again") |
| Account | My tickets and my bookings (load more), full refund of a paid booking before the event (confirm first), change of password. A user with `mustChangePassword` is sent to `/change-password` from every page |
| Responses | `src/api/guards.ts` checks token, booking, payment and ticket answers; an empty or malformed 2xx body is an error (`UNEXPECTED_RESPONSE`) |
| Bundles | Pages are lazy chunks (`src/app/router.tsx`); Motion runs as `LazyMotion` + `m.*` with features in their own chunk; three.js loads only with the home hero |
| Payment | Only the test provider of payment-service (`tok_success` / `tok_fail`). The page says so; Payme / Click / Uzum come with stage 4 |
| Confirmation | If payment-service answers `BOOKING_CONFIRMATION_PENDING`, the site waits while the backend confirms by itself (polling, up to 2 minutes) |
| Languages | uz / ru / en (`src/shared/i18n`). TypeScript and tests check that all dictionaries have the same keys and placeholders |
| 3D | three.js / React Three Fiber club stage in the hero (`src/site/StageScene.tsx`, `src/site/stage/`): moving heads in haze, lasers, LED wall, DJ, instanced crowd animated in the vertex shader, confetti on the drop, all on one 124 BPM show clock (`stage/beat.ts`, no audio). Flashes stay under 3 per second (WCAG 2.3.1). Quality tiers (`src/shared/ui/sceneQuality.ts`): **high** on desktops (antialiasing, pixel ratio ≤ 1.5, 8 beams, 3 laser fans, 3 real lights), **low** on phones, tablets and weak computers (pixel ratio ≤ 1.25, no antialiasing, 4 beams, 1 fan, 1 real light), lowered after a frame-rate check of the first drop, about 4 s after start (median frame; high → low → CSS poster). No WebGL or data saver → CSS version (three.js is not downloaded). Reduced motion → one still, fully lit frame. The scene stops offscreen, in a hidden tab and with the pause button |
| Accessibility | Skip link, visible focus, seat buttons with full labels and `aria-pressed`, focus moves to the first invalid field and to the success heading, live regions for messages |

### Production serving (`Dockerfile`, `nginx/default.conf.template`)

- **Image.** Unprivileged nginx serves the build; `/api/` is proxied to `API_UPSTREAM` (default
  `api-gateway:8080`). Same origin, so CORS is not needed and the SameSite=Strict cookie works.
- **Gateway address.** It is resolved again every 10 s (`DNS_RESOLVER`), so a recreated gateway container
  (new IP) does not break the site.
- **Security headers:** a strict `Content-Security-Policy` (scripts only from the site itself), `X-Frame-Options`,
  `nosniff`, `Referrer-Policy`, `Permissions-Policy`, `Cross-Origin-Opener-Policy`. One definition
  (`nginx/security-headers.conf`) included in every location, `/assets` too; HSTS comes from Caddy (profile `tls`).
- **Image build** runs `npm run lint && npm test` before `npm run build`.
- **Caching:** `/assets/*` (hashed names) for a year; `/images/*` (event photos, names without a hash) for a week,
  then revalidated; a missing image is a 404, not `index.html`; `index.html` is never cached.
- **Visitor address.** nginx overwrites `X-Forwarded-For` with the visitor's address. The gateway trusts exactly
  one proxy (`RATE_LIMIT_TRUSTED_PROXIES=1`), so rate limits are per visitor, not per nginx.

### Event images (`public/images/events/`)

Every photo is a set of four WebP files with one **slug**: `<slug>-card.webp` (4:5, 800x1000, the list card),
`<slug>-cover.webp` (16:9, 1920x1080, hero of the event page), `<slug>-sm.webp` (4:5, 400x500, phones / `srcset`),
`<slug>-blur.webp` (20x25, tiny low-res placeholder - stretch it with a CSS blur filter). The API stores only the card path
(`imageUrl: "/images/events/<slug>-card.webp"`); the other three are to be derived by replacing `-card.webp`,
and an `imageUrl` with another name on our site used as is for every size (the UI does not show photos yet -
poster stage). The API also accepts `https://` image
URLs, but the site's CSP (`img-src 'self' data: blob:`) blocks other hosts: such an image is not shown until its
host is added to `img-src` in `nginx/security-headers.conf`.
New photo: `scripts/convert-event-image.sh <photo> <slug> [focusY]` (cwebp + sips, nothing added to
`package.json`), then a line in `public/images/events/CREDITS.md` (author, source, license). The demo photos are
free Unsplash License stock photos.

### Not in this version (backend stage 4)

These need backend support first:
- showing event categories, cities and photos on the site (the API and the photos are there, the UI uses
  generated artwork until the poster stage);
- an idempotency key for creating bookings: if the answer is lost (timeout), the seat may stay held until the
  hold expires;
- real payment providers.
