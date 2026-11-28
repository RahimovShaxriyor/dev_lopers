/* global document, window, WebGL2RenderingContext, MediaRecorder */
import assert from 'node:assert/strict';
import { mkdirSync, writeFileSync } from 'node:fs';
import { chromium } from 'playwright-core';

// UI fixtures only: no bookings or backend changes.
const base = process.argv[2] ?? 'http://127.0.0.1:5173';
const out = new URL('./screenshots/', import.meta.url).pathname;
mkdirSync(out, { recursive: true });
const event = { id: 991, title: 'Концерт симфонического оркестра — Музыка большого города 2026', description: 'Вечер живой музыки', venue: 'Ташкент', startsAt: '2026-12-20T14:00:00Z', status: 'PUBLISHED' };
const seats = Array.from({ length: 72 }, (_, i) => ({ id: i + 1, eventId: 991, rowLabel: String.fromCharCode(65 + Math.floor(i / 12)), seatNumber: i % 12 + 1, priceMinor: 12000000, currency: 'UZS', status: i === 1 ? 'SOLD' : 'AVAILABLE', heldUntil: null }));
const browser = await chromium.launch({ executablePath: process.env.CHROME_PATH ?? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', args: ['--use-angle=metal'] });
const errors = [];
try {
  for (const width of [1440, 768, 375, 320]) {
    const context = await browser.newContext({ viewport: { width, height: 900 } });
    await context.route('**/api/**', async route => {
      const path = new URL(route.request().url()).pathname;
      if (!path.startsWith('/api/')) return route.continue();
      await route.fulfill({ status: path.includes('/auth/') ? 401 : 200, json: path === '/api/events' ? { items: [event] } : path === '/api/seats' ? seats : event });
    });
    await context.addInitScript(() => {
      window.drawCalls = 0;
      for (const method of ['drawElements', 'drawArrays', 'drawElementsInstanced', 'drawArraysInstanced']) {
        const original = WebGL2RenderingContext.prototype[method];
        WebGL2RenderingContext.prototype[method] = function (...args) { window.drawCalls++; return original.apply(this, args); };
      }
    });
    const page = await context.newPage();
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', message => { if (message.type() === 'error' && !message.text().includes('401')) errors.push(message.text()); });
    await page.goto(base, { waitUntil: 'networkidle' });
    await page.waitForTimeout(800);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth), false);
    await page.screenshot({ path: `${out}ui-home-${width}.png` });
    if (width === 1440) {
      assert.ok(await page.evaluate(() => window.drawCalls) > 0);
      const canvas = page.locator('canvas').first();
      const before = await canvas.screenshot();
      await page.waitForTimeout(2000);
      assert.notDeepEqual(await canvas.screenshot(), before, 'the concert image must visibly change');
      const video = await canvas.evaluate(async element => {
        const stream = element.captureStream(24);
        const recorder = new MediaRecorder(stream, { mimeType: 'video/webm' });
        const chunks = [];
        recorder.ondataavailable = event => chunks.push(event.data);
        const finished = new Promise(resolve => { recorder.onstop = resolve; });
        recorder.start();
        await new Promise(resolve => setTimeout(resolve, 3000));
        recorder.stop();
        await finished;
        stream.getTracks().forEach(track => track.stop());
        return Array.from(new Uint8Array(await new Blob(chunks).arrayBuffer()));
      });
      writeFileSync(`${out}live-stage.webm`, Buffer.from(video));
      await page.getByRole('button', { name: 'Приостановить анимацию' }).click();
      await page.waitForTimeout(400);
      const frozen = await canvas.screenshot();
      await page.waitForTimeout(400);
      assert.deepEqual(await canvas.screenshot(), frozen, 'pause must freeze the rendered image');
      await page.getByRole('button', { name: 'Продолжить анимацию' }).click();
      await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
      await page.waitForTimeout(600);
      const paused = await page.evaluate(() => window.drawCalls);
      await page.waitForTimeout(300);
      assert.equal(await page.evaluate(() => window.drawCalls), paused, 'offscreen rendering');
      await page.evaluate(() => window.scrollTo(0, 0));
      await page.waitForTimeout(600);
      assert.ok(await page.evaluate(() => window.drawCalls) > paused);
      await page.emulateMedia({ reducedMotion: 'reduce' });
      await page.waitForTimeout(600);
      const reduced = await page.evaluate(() => window.drawCalls);
      await page.waitForTimeout(300);
      assert.equal(await page.evaluate(() => window.drawCalls), reduced);
    }
    if (width < 768) {
      await page.getByRole('combobox').selectOption('en');
      assert.equal(await page.locator('html').getAttribute('lang'), 'en');
      await page.getByRole('combobox').selectOption('ru');
    }
    await page.goto(`${base}/events/991/seats`, { waitUntil: 'networkidle' });
    const free = page.locator('button[data-state="free"]');
    await free.first().focus();
    await page.keyboard.press('ArrowRight');
    assert.match(await page.locator(':focus').getAttribute('aria-label'), /место 3,/);
    await page.keyboard.press('ArrowDown');
    assert.match(await page.locator(':focus').getAttribute('aria-label'), /Ряд B, место 3,/);
    await page.keyboard.press('Space');
    assert.equal(await page.locator('button[data-state="selected"]').count(), 1);
    assert.equal(await page.locator('button[data-state="taken"]:not(:disabled)').count(), 0);
    assert.equal(await page.locator('button[data-state][tabindex="0"]').count(), 1);
    if (width < 768) {
      const box = await free.first().boundingBox();
      assert.ok(box.width >= 44 && box.height >= 44);
    }
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth), false);
    await page.screenshot({ path: `${out}ui-seats-${width}.png`, fullPage: true });
    await context.close();
  }
  assert.deepEqual(errors, []);
  console.log('UI regression passed: four widths, keyboard seats, mobile language, WebGL pause/resume, reduced motion, no browser errors.');
} finally { await browser.close(); }
