// Browser check of the three concepts with the locally installed Google Chrome (playwright-core).
//
//   npm run dev                                   # or: npm run build && npm run preview
//   node scripts/browser-check.mjs [baseUrl]      # default http://localhost:5173
//
// For every concept page and viewport (1440/1280/768/390) it records console errors, failed requests
// and horizontal overflow, and saves screenshots to scripts/screenshots/. It also walks through the
// booking flow (event -> seats -> checkout -> demo success) and repeats key pages without WebGL and
// with prefers-reduced-motion. Exit code 1 if any problem was found.
import { mkdirSync } from 'node:fs';
/* global document, window -- used inside page.evaluate(), which runs in the browser */
import { chromium } from 'playwright-core';

const BASE = process.argv[2] ?? 'http://localhost:5173';
const OUT = new URL('./screenshots/', import.meta.url).pathname;
const CHROME = process.env.CHROME_PATH ?? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
const CONCEPTS = ['neo-event', 'minimal-luxury', 'immersive'];
const VIEWPORTS = [
  { name: 'desktop-1440', width: 1440, height: 900 },
  { name: 'laptop-1280', width: 1280, height: 800 },
  { name: 'tablet-768', width: 768, height: 1024, isMobile: true, hasTouch: true },
  { name: 'mobile-390', width: 390, height: 844, isMobile: true, hasTouch: true, deviceScaleFactor: 2 },
];

mkdirSync(OUT, { recursive: true });
const problems = [];

async function inspect(page, label) {
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  if (overflow > 0) {
    problems.push(`${label}: horizontal overflow ${overflow}px`);
  }
}

function watch(page, label) {
  page.on('console', (message) => {
    if (message.type() === 'error') {
      problems.push(`${label}: console error: ${message.text()}`);
    }
  });
  page.on('pageerror', (error) => problems.push(`${label}: page error: ${error.message}`));
  page.on('requestfailed', (request) => problems.push(`${label}: request failed: ${request.url()}`));
}

async function open(context, path, label, screenshot) {
  const page = await context.newPage();
  watch(page, label);
  await page.goto(BASE + path, { waitUntil: 'networkidle' });
  await page.waitForTimeout(1200); // demo API latency + entrance animations
  await inspect(page, label);
  if (screenshot) {
    await page.screenshot({ path: `${OUT}${screenshot}.png`, fullPage: false });
  }
  return page;
}

async function bookingFlow(context, concept, label) {
  const page = await open(context, `/concept/${concept}/event/1`, `${label} event`, `${concept}-event-${label}`);
  await page.getByRole('link', { name: /Выбрать места|Choose seats|Joy tanlash/ }).first().click();
  await page.waitForTimeout(1200);
  await inspect(page, `${label} seats`);
  const free = page.locator('button[aria-pressed="false"]:not([aria-disabled="true"])[aria-label*=","]');
  await free.nth(3).click();
  await free.nth(5).click();
  await page.screenshot({ path: `${OUT}${concept}-seats-${label}.png` });
  await page.getByRole('link', { name: /Продолжить|Continue|Davom etish/ }).first().click();
  await page.waitForTimeout(1200);
  await inspect(page, `${label} checkout`);
  await page.getByRole('button', { name: /Продолжить \(демо\)|Continue \(demo\)|Davom etish \(demo\)/ }).click();
  const errorsShown = await page.locator('[aria-invalid="true"]').count();
  if (errorsShown === 0) {
    problems.push(`${label} checkout: empty form was accepted`);
  }
  if (!(await page.evaluate(() => document.activeElement?.getAttribute('aria-invalid') === 'true'))) {
    problems.push(`${label} checkout: focus did not move to the first invalid field`);
  }
  await page.getByLabel(/Имя и фамилия|Full name|Ism va familiya/).fill('Demo User');
  await page.getByLabel(/Электронная почта|Email|Elektron pochta/).fill('demo@example.com');
  await page.getByLabel(/Телефон|Phone|Telefon/).fill('+998 90 123 45 67');
  await page.getByRole('checkbox').check();
  await page.screenshot({ path: `${OUT}${concept}-checkout-${label}.png` });
  await page.getByRole('button', { name: /Продолжить \(демо\)|Continue \(demo\)|Davom etish \(demo\)/ }).click();
  await page.getByText(/DEMO-[A-Z0-9]{6}/).waitFor({ timeout: 5000 });
  await page.waitForTimeout(900);
  if ((await page.evaluate(() => document.activeElement?.tagName)) !== 'H1') {
    problems.push(`${label} success: focus is not on the success heading`);
  }
  if ((await page.locator('a[href="/concepts"]:visible').count()) === 0) {
    problems.push(`${label}: no visible link back to /concepts`);
  }
  await page.screenshot({ path: `${OUT}${concept}-success-${label}.png` });
  await page.close();
}

const browser = await chromium.launch({ executablePath: CHROME, args: ['--use-angle=metal', '--enable-unsafe-swiftshader'] });
try {
  // concepts page
  for (const viewport of [VIEWPORTS[0], VIEWPORTS[3]]) {
    const context = await browser.newContext({ viewport, ...viewport, locale: 'ru-RU' });
    await (await open(context, '/concepts', `concepts ${viewport.name}`, `concepts-${viewport.name}`)).close();
    await context.close();
  }
  for (const concept of CONCEPTS) {
    for (const viewport of VIEWPORTS) {
      const context = await browser.newContext({ viewport, ...viewport, locale: 'ru-RU' });
      const label = `${concept} ${viewport.name}`;
      await (await open(context, `/concept/${concept}`, label, `${concept}-home-${viewport.name}`)).close();
      if (viewport.name === 'desktop-1440' || viewport.name === 'mobile-390') {
        await bookingFlow(context, concept, viewport.name);
      }
      await context.close();
    }
  }
  // header link "#events" from an inner page scrolls to the list (after the page transition)
  for (const concept of CONCEPTS) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const page = await open(context, `/concept/${concept}/event/1`, `${concept} hash-link`, null);
    await page.locator(`header a[href$="#events"]`).first().click();
    await page.waitForTimeout(1500);
    const visible = await page.evaluate(() => {
      const box = document.getElementById('events')?.getBoundingClientRect();
      return Boolean(box && box.top < window.innerHeight && box.bottom > 0);
    });
    if (!visible) {
      problems.push(`${concept}: header link to #events did not scroll to the events`);
    }
    await page.close();
    await context.close();
  }

  // without WebGL and with reduced motion
  const noWebgl = await chromium.launch({ executablePath: CHROME, args: ['--disable-webgl', '--disable-3d-apis'] });
  for (const concept of CONCEPTS) {
    const context = await noWebgl.newContext({ viewport: { width: 1440, height: 900 } });
    await (await open(context, `/concept/${concept}`, `${concept} no-webgl`, `${concept}-home-no-webgl`)).close();
    await context.close();
  }
  await noWebgl.close();
  for (const concept of CONCEPTS) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' });
    await (await open(context, `/concept/${concept}`, `${concept} reduced-motion`, `${concept}-home-reduced-motion`)).close();
    await context.close();
  }
  // error state
  const context = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  for (const concept of CONCEPTS) {
    const page = await open(context, `/concept/${concept}?demoError=1`, `${concept} error-state`, `${concept}-error-state`);
    if ((await page.getByRole('alert').count()) === 0) {
      problems.push(`${concept}: error state is not shown with ?demoError=1`);
    }
    await page.close();
  }
  await context.close();
} finally {
  await browser.close();
}

// simulated network errors are expected on the ?demoError pages
const real = problems.filter((problem) => !problem.includes('error-state'));
console.log(real.length === 0 ? 'Browser check: no problems' : `Browser check: ${real.length} problems`);
for (const problem of real) {
  console.log(' - ' + problem);
}
console.log(`Screenshots: ${OUT}`);
process.exit(real.length === 0 ? 0 : 1);
