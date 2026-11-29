// End-to-end check of the web site against the REAL backend, with the installed Google Chrome.
//
//   docker compose up -d --build --wait            # whole system, site on http://localhost:3000
//   node scripts/e2e.mjs [baseUrl]                  # default http://localhost:3000
//
// It registers a new user and buys tickets through the UI (in its own event, cancelled at the end):
//   home -> event -> seats -> sign up -> reserve -> declined test card -> successful test card -> QR tickets
//   -> ticket page -> account (my tickets, my bookings, refund, change password) -> log out -> log in again.
// It also opens the home page at 1440/768/390 px, without WebGL and with reduced motion, and fails on console
// errors (including CSP violations), failed requests and horizontal scrolling. Screenshots: scripts/screenshots/.
/* global document -- used inside page.evaluate(), which runs in the browser */
import { mkdirSync, readFileSync } from 'node:fs';
import { chromium } from 'playwright-core';

const BASE = process.argv[2] ?? 'http://localhost:3000';
const OUT = new URL('./screenshots/', import.meta.url).pathname;
const CHROME =
  process.env.CHROME_PATH ??
  (process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : '/usr/bin/google-chrome');
// GPU backend for WebGL in headless Chrome on macOS; other systems use their default
const GPU_ARGS = process.platform === 'darwin' ? ['--use-angle=metal'] : [];
mkdirSync(OUT, { recursive: true });
const problems = [];

function watch(page, label) {
  page.on('console', (message) => {
    // 4xx answers of the API are expected in this scenario (declined card, refresh without a session)
    if (message.type() === 'error' && !/status of 4\d\d/.test(message.text())) {
      problems.push(`${label}: console error: ${message.text()}`);
    }
  });
  page.on('pageerror', (error) => problems.push(`${label}: page error: ${error.message}`));
  page.on('requestfailed', (request) => {
    if (!request.failure()?.errorText.includes('ERR_ABORTED')) {
      problems.push(`${label}: request failed: ${request.url()} ${request.failure()?.errorText}`);
    }
  });
}

async function checkLayout(page, label) {
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  if (overflow > 0) {
    problems.push(`${label}: horizontal overflow ${overflow}px`);
  }
}

/** Administrator from ADMIN_EMAIL / ADMIN_PASSWORD or IDENTITY_ADMIN_* in ../.env (same as e2e-smoke.sh). */
function adminCredentials() {
  let env = '';
  try {
    env = readFileSync(new URL('../../.env', import.meta.url), 'utf8');
  } catch {
    // no .env: only the environment variables
  }
  const fromEnv = (key) => env.match(new RegExp(`^${key}=(.*)$`, 'm'))?.[1]?.trim();
  return {
    email: process.env.ADMIN_EMAIL ?? fromEnv('IDENTITY_ADMIN_EMAIL'),
    password: process.env.ADMIN_PASSWORD ?? fromEnv('IDENTITY_ADMIN_PASSWORD'),
  };
}

async function api(path, { method = 'GET', body, token } = {}) {
  const response = await fetch(`${BASE}/api${path}`, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    throw new Error(`${method} ${path}: HTTP ${response.status} ${await response.text()}`);
  }
  return response.status === 204 ? null : response.json();
}

async function findEventWithFreeSeats() {
  const events = (await api('/events?status=PUBLISHED&page=0&size=100')).items;
  for (const event of events) {
    const seats = await api(`/seats?eventId=${event.id}`);
    if (seats.filter((seat) => seat.status === 'AVAILABLE').length >= 4) {
      return event.id;
    }
  }
  return null;
}

/**
 * A fresh system (CI) makes the first administrator change the password from .env first (403 PASSWORD_CHANGE_REQUIRED
 * otherwise): with E2E_ALLOW_ADMIN_RESET=1 (CI only) change it and change it back, so the value in .env keeps working.
 */
async function adminAccessToken(email, password) {
  // the administrator is refused (stale password in .env, blocked, locked): the caller may fall back; other errors fail the run
  const tokens = await api('/auth/login', { method: 'POST', body: { email, password } }).catch((error) => {
    throw Object.assign(error, {
      adminLogin: /^POST \/auth\/login: HTTP (401|403) |^POST \/auth\/login: HTTP 429 .*ACCOUNT_LOCKED/s.test(error.message),
    });
  });
  if (!tokens.mustChangePassword) {
    return tokens.accessToken;
  }
  if (process.env.E2E_ALLOW_ADMIN_RESET !== '1') {
    const error = new Error('The administrator must change the password first (on a throwaway system: E2E_ALLOW_ADMIN_RESET=1)');
    throw Object.assign(error, { adminLogin: true });
  }
  const changed = await api('/auth/change-password', {
    method: 'POST',
    token: tokens.accessToken,
    body: { currentPassword: password, newPassword: `${password}-e2e` },
  });
  const back = await api('/auth/change-password', {
    method: 'POST',
    token: changed.accessToken,
    body: { currentPassword: `${password}-e2e`, newPassword: password },
  });
  return back.accessToken;
}

/**
 * A published event with 6 seats, created by the administrator, so the run neither uses up the demo seats nor depends
 * on them. It is cancelled at the end (cancelTestEvent), so it does not stay on the site.
 */
async function createTestEvent(email, password, onCreated) {
  const accessToken = await adminAccessToken(email, password);
  const startsAt = new Date(Date.now() + 14 * 24 * 3600 * 1000).toISOString();
  const event = await api('/events', {
    method: 'POST',
    token: accessToken,
    body: { title: `E2E Concert ${Date.now()}`, description: 'Created by scripts/e2e.mjs', venue: 'Test Hall', startsAt, status: 'PUBLISHED' },
  });
  onCreated(event.id); // cancelled at the end even if adding the seats fails
  await api('/seats', {
    method: 'POST',
    token: accessToken,
    body: {
      eventId: event.id,
      seats: [1, 2, 3, 4, 5, 6].map((seatNumber) => ({ rowLabel: 'A', seatNumber, priceMinor: 12_000_000 })),
    },
  });
  return event.id;
}

/**
 * Cancels the run's event (its paid bookings are refunded by booking-service like after any cancellation).
 * Logs in again: the token from the start of the run may have expired (15 min).
 */
async function cancelTestEvent(id, { email, password }) {
  const accessToken = await adminAccessToken(email, password);
  const event = await api(`/events/${id}`, { token: accessToken });
  if (event.status !== 'PUBLISHED') {
    return;
  }
  const { title, description, venue, startsAt } = event;
  await api(`/events/${id}`, {
    method: 'PUT',
    token: accessToken,
    body: { title, description, venue, startsAt, status: 'CANCELLED' },
  });
}

function step(name) {
  console.log(`  - ${name}`);
}

const browser = await chromium.launch({ executablePath: CHROME, args: GPU_ARGS });
let testEventId = null;
try {
  // ---------- layouts ----------
  for (const viewport of [
    { name: 'desktop-1440', width: 1440, height: 900 },
    { name: 'tablet-768', width: 768, height: 1024, isMobile: true, hasTouch: true },
    { name: 'mobile-390', width: 390, height: 844, isMobile: true, hasTouch: true, deviceScaleFactor: 2 },
  ]) {
    const context = await browser.newContext({ viewport, ...viewport, locale: 'ru-RU' });
    const page = await context.newPage();
    watch(page, `home ${viewport.name}`);
    await page.goto(BASE, { waitUntil: 'networkidle' });
    await page.waitForTimeout(1500);
    await checkLayout(page, `home ${viewport.name}`);
    await page.screenshot({ path: `${OUT}home-${viewport.name}.png` });
    await context.close();
  }

  // ---------- purchase with a new account ----------
  console.log('Purchase scenario:');
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'ru-RU' });
  const page = await context.newPage();
  watch(page, 'purchase');
  await page.goto(BASE, { waitUntil: 'networkidle' });

  step('open an event with free seats (its own one when admin credentials are known)');
  const admin = adminCredentials();
  let eventId;
  if (admin.email && admin.password) {
    eventId = await createTestEvent(admin.email, admin.password, (id) => {
      testEventId = id;
    }).catch((error) => {
      // only when the administrator is refused (must change the password, stale .env password, blocked, locked):
      // buy in an existing event as before; other errors (creating the event or its seats) fail the run
      if (!error.adminLogin) {
        throw error;
      }
      console.log(`    (no own test event: ${error.message})`);
      return null;
    });
  }
  eventId ??= await findEventWithFreeSeats();
  if (eventId === null) {
    throw new Error('No event with free seats and no own test event (admin credentials: ADMIN_EMAIL / ADMIN_PASSWORD)');
  }
  await page.goto(`${BASE}/events/${eventId}`, { waitUntil: 'networkidle' });
  await page.screenshot({ path: `${OUT}event.png` });
  await page.getByRole('link', { name: 'Выбрать места' }).first().click();

  step('choose two seats');
  await page.waitForSelector('button[aria-pressed="false"][data-state="free"]');
  await checkLayout(page, 'seats');
  const free = page.locator('button[data-state="free"]');
  await free.nth(0).click();
  await free.nth(1).click(); // the first one is now "selected", so nth(1) is another free seat
  await page.screenshot({ path: `${OUT}seats.png` });
  await page.getByRole('button', { name: 'Войти и продолжить' }).click();

  step('sign up (the login page offers it and keeps the way back)');
  await page.waitForURL(/\/login\?next=/);
  await page.getByRole('link', { name: /Зарегистрируйтесь/ }).click();
  await page.waitForURL(/\/register\?next=/);
  await page.getByRole('button', { name: 'Создать аккаунт' }).click();
  if ((await page.locator('[aria-invalid="true"]').count()) === 0) {
    problems.push('register: empty form was accepted');
  }
  const email = `e2e-${Date.now()}@example.com`;
  await page.getByLabel('Электронная почта').fill(email);
  await page.getByLabel('Пароль').fill('e2e-password-1');
  await page.getByRole('button', { name: 'Создать аккаунт' }).click();
  await page.waitForURL(/\/checkout$/);

  step('reserve the seats');
  await page.getByRole('button', { name: 'Забронировать' }).click();
  await page.getByText(/Места закреплены за вами ещё \d+:\d\d/).waitFor();
  await page.screenshot({ path: `${OUT}checkout-payment.png` });

  step('declined test card shows an error and keeps the reservation');
  await page.getByLabel(/Отказ банка/).check();
  await page.getByRole('button', { name: /Оплатить/ }).click();
  await page.getByRole('alert').filter({ hasText: 'Банк отклонил оплату' }).waitFor();

  step('successful test card gives tickets with QR codes');
  await page.getByLabel(/Успешная оплата/).check();
  await page.getByRole('button', { name: /Оплатить/ }).click();
  try {
    await page.getByRole('heading', { name: 'Билеты оформлены' }).waitFor({ timeout: 90_000 });
  } catch (error) {
    await page.screenshot({ path: `${OUT}failure.png` });
    console.log('Page text at failure:', (await page.locator('main').innerText()).slice(0, 600));
    throw error;
  }
  const qrCount = await page.getByRole('img', { name: 'QR-код билета' }).count();
  if (qrCount !== 2) {
    problems.push(`success: expected 2 QR codes, found ${qrCount}`);
  }
  if ((await page.evaluate(() => document.activeElement?.tagName)) !== 'H1') {
    problems.push('success: focus is not on the heading');
  }
  await page.waitForTimeout(1000);
  await page.screenshot({ path: `${OUT}success.png` });

  step('ticket page, reload keeps the session (HttpOnly refresh cookie)');
  await page.getByRole('link', { name: 'Открыть билет' }).first().click();
  await page.waitForURL(/\/tickets\//);
  await page.reload({ waitUntil: 'networkidle' });
  await page.getByRole('img', { name: 'QR-код билета' }).waitFor();
  await page.screenshot({ path: `${OUT}ticket.png` });
  const visibleToJs = await page.evaluate(() => document.cookie.includes('chipta_refresh'));
  if (visibleToJs) {
    problems.push('the refresh cookie is readable from JavaScript');
  }

  step('cancel releases the held seat right away');
  await page.goto(`${BASE}/events/${eventId}/seats`, { waitUntil: 'networkidle' });
  const seatButton = page.locator('button[data-state="free"]').first();
  const seatLabel = await seatButton.getAttribute('aria-label');
  await seatButton.click();
  await page.getByRole('button', { name: 'Продолжить' }).click();
  await page.getByRole('button', { name: 'Забронировать' }).click();
  await page.getByRole('button', { name: 'Отменить бронь' }).click();
  // back to the order review: the selection is kept, the hold is gone
  await page.getByRole('button', { name: 'Забронировать' }).waitFor();
  const seatsAfter = await api(`/seats?eventId=${eventId}`);
  const released = seatsAfter.some(
    (seat) => seat.status === 'AVAILABLE' && seatLabel?.startsWith(`Ряд ${seat.rowLabel}, место ${seat.seatNumber},`),
  );
  if (!released) {
    problems.push('cancel: the seat is still held after "Cancel the booking"');
  }

  step('account: my tickets and bookings, refund of one paid booking');
  await page.getByRole('link', { name: 'Профиль' }).click();
  await page.getByText(email).waitFor();
  const tickets = page.getByRole('region', { name: 'Мои билеты' });
  await tickets.getByRole('link', { name: 'Билет и QR-код' }).first().waitFor();
  const ticketLinks = await tickets.getByRole('link', { name: 'Билет и QR-код' }).count();
  if (ticketLinks !== 2) {
    problems.push(`account: expected 2 tickets, found ${ticketLinks}`);
  }
  const bookings = page.getByRole('region', { name: 'Мои бронирования' });
  await bookings.getByRole('button', { name: 'Вернуть деньги' }).first().click();
  await bookings.getByRole('button', { name: 'Да, вернуть' }).click();
  await bookings.getByText(/Деньги возвращены|Идёт возврат денег/).first().waitFor({ timeout: 60_000 });
  await checkLayout(page, 'account');
  await page.screenshot({ path: `${OUT}account.png`, fullPage: true });

  step('account: change the password, log in with the new one');
  const passwordForm = page.getByRole('region', { name: 'Смена пароля' });
  await passwordForm.getByLabel('Текущий пароль').fill('e2e-password-1');
  await passwordForm.getByLabel('Новый пароль', { exact: true }).fill('e2e-password-2');
  await passwordForm.getByLabel('Повторите новый пароль').fill('e2e-password-2');
  await passwordForm.getByRole('button', { name: 'Сменить пароль' }).click();
  await passwordForm.getByText('Пароль изменён').waitFor();

  step('log out');
  await page.getByRole('button', { name: 'Выйти' }).click();
  await page.getByRole('link', { name: 'Войти' }).waitFor();
  await page.goto(`${BASE}/account`, { waitUntil: 'networkidle' });
  await page.waitForURL(/\/login\?next=%2Faccount/);
  await page.getByLabel('Электронная почта').fill(email);
  await page.getByLabel('Пароль').fill('e2e-password-2');
  await page.getByRole('button', { name: 'Войти' }).click();
  await page.waitForURL(/\/account$/);
  await page.getByText(email).waitFor();
  await context.close();

  // ---------- without WebGL, reduced motion, unknown page ----------
  const noWebgl = await chromium.launch({ executablePath: CHROME, args: ['--disable-webgl', '--disable-3d-apis'] });
  const plain = await noWebgl.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' });
  const plainPage = await plain.newPage();
  watch(plainPage, 'no-webgl');
  await plainPage.goto(BASE, { waitUntil: 'networkidle' });
  await plainPage.waitForTimeout(800);
  await plainPage.screenshot({ path: `${OUT}home-no-webgl.png` });
  await plainPage.goto(`${BASE}/no/such/page`, { waitUntil: 'networkidle' });
  await plainPage.getByRole('heading', { name: 'Страница не найдена' }).waitFor();
  await noWebgl.close();
} finally {
  await browser.close();
  if (testEventId !== null) {
    await cancelTestEvent(testEventId, adminCredentials()).catch((error) =>
      problems.push(`cleanup: test event ${testEventId} is still published: ${error.message}`),
    );
  }
}

console.log(problems.length === 0 ? 'E2E: no problems' : `E2E: ${problems.length} problems`);
for (const problem of problems) {
  console.log(' - ' + problem);
}
console.log(`Screenshots: ${OUT}`);
process.exit(problems.length === 0 ? 0 : 1);
