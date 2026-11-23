# Chipta — Frontend Design Concepts

Three interactive design concepts for the Chipta ticket booking frontend (Dev_lopers). They are
**prototypes to compare and choose from**, not the production frontend:

- the data is **demo** (invented events, prices and venues);
- no request goes to the backend;
- no payment is made.

| Concept | Route | Idea |
|---|---|---|
| 1. Neo Event | `/concept/neo-event` | Dark futuristic: neon, glass, a 3D holographic ticket in glowing orbits that follows the cursor |
| 2. Minimal Luxury | `/concept/minimal-luxury` | Light and calm: serif type, editorial list, three paper tickets in 3D that tilt like real objects |
| 3. Immersive | `/concept/immersive` | Cinematic: a 3D concert stage with sweeping light beams and a crowd, colours follow the event, depth on scroll |

`/concepts` is the page for switching between and comparing the three concepts.

Each concept has the same four screens, each with its own layout:
- home: hero, search, categories and events;
- event page;
- seat selection;
- checkout with a demo success screen.

## Run

Requirements: Node.js 22+.

```bash
cd frontend-concepts
npm install
npm run dev            # http://localhost:5173/concepts
# or the production build:
npm run build && npm run preview   # http://localhost:4173/concepts
```

Useful address flags:

| Flag | Effect |
|---|---|
| `?noWebGL` | Show the static (non-WebGL) version of the 3D heroes |
| `?demoError` | Simulate a network error, to see the error states |

## Checks

```bash
npm run typecheck      # TypeScript strict
npm run lint           # ESLint (typescript-eslint strict + react-hooks)
npm run test           # Vitest: seat rules, money/time formatting, search, form validation, i18n
npm run build
npm run check:browser  # needs a running server (dev or preview) and Google Chrome
```

`check:browser` runs `scripts/browser-check.mjs` with the installed Google Chrome (via `playwright-core`). It:
- opens every concept at 1440, 1280, 768 and 390 px;
- goes through the booking flow (event → seats → checkout → demo success);
- repeats the home pages without WebGL and with `prefers-reduced-motion`, and checks the error state;
- fails on console errors, failed requests or horizontal scrolling;
- saves screenshots to `scripts/screenshots/`.

## How it is built

```
src/
  app/            router, /concepts page, root layout (MotionConfig reducedMotion="user")
  concepts/
    registry.ts   the three concepts and their routes (each is a separate lazy-loaded chunk)
    neo/          Layout, Home, Event, Seats, Checkout, 3D scene, styles
    luxury/       ... its own components and styles
    immersive/    ... its own components and styles
  shared/
    data/         demo events + a fake repository with latency (same shape as the backend API)
    domain/       seat map, booking rules, money and date formatting, search - pure functions, unit tested
    booking/      selected seats (sessionStorage), seat selection and checkout hooks
    i18n/         uz / ru / en dictionaries (TypeScript checks that all keys exist)
    hooks/        async loading, device checks (WebGL, compact screen, reduced motion)
    ui/           Scene3D (3D or static fallback), generated posters, demo QR, shared form fields
```

**Business logic is shared, the look is not.** Seat rules, prices, validation and data loading live in
`shared/` and are written once. Each concept has its own components, layouts and CSS Modules.

**Data shapes follow the backend.** Events and seats use the shapes of `EventResponse` and `SeatResponse`
from the API. Money is an integer in tiyin; time is UTC, shown in Tashkent time. The demo repository can
later be replaced by real API calls.

### 3D and performance

| Concept | Scene (React Three Fiber) | Effects |
|---|---|---|
| Neo | glass ticket with a printed face, 3 glowing orbit rings, 700 light particles | cursor parallax of the camera, floating, additive halo |
| Luxury | 3 paper tickets in a fan, soft contact shadow | damped spring tilt towards the cursor, gentle floating |
| Immersive | stage, LED wall, 5 sweeping light cones, 320-person instanced crowd, haze | camera rises and moves back with scroll, beam colours follow the event |

How the scenes are kept light:
- **Loading.** three.js (~240 KB gzip) is downloaded only when a 3D hero is actually shown.
- **Phones and tablets** (≤ 767 px or touch screens up to 1024 px) get a static CSS/SVG version instead of WebGL.
- **No WebGL or a WebGL error:** the static version is shown, with a short note.
- **Reduced motion.** With `prefers-reduced-motion`:
  - the scene is drawn once and stays still (`frameloop="demand"`);
  - Motion and CSS animations are reduced;
  - scroll-linked effects (parallax, card tilt) are switched off.
- **Rendering.** There is no post-processing: glow comes from emissive and additive materials.
  The device pixel ratio is capped at 1.5–1.75.

Libraries: React 19, React Router 7, three, @react-three/fiber, @react-three/drei (only RoundedBox, Float and
ContactShadows), Motion. Fonts are self-hosted with @fontsource (Exo 2, Cormorant, Unbounded, Manrope, Inter).
GSAP is not used: Motion covers everything here.

### Accessibility

- **Keyboard:** "Skip to content" link, visible focus everywhere, every action is a real button or link.
- **Seats** are buttons with a full spoken label ("Row B, seat 7, 250 000 so'm, taken") and `aria-pressed`.
  Taken seats are `aria-disabled` and explain why they cannot be chosen.
- **Form errors** are linked to their fields (`aria-describedby`, `aria-invalid`).
- **Live regions** announce result counts, seat messages and the featured event of the Immersive hero.
- **Focus.** After a failed submit, focus moves to the first invalid field; after the demo booking, to the
  success heading.
- **Language.** The tab title follows the language, and so do the texts printed on the 3D tickets.
