// fold-interaction.mjs — drives the live Fold 8 inner-screen prototypes in the story board
// (spec/story-board/index.html) and asserts the NAV-3 / NAV-4 behaviour from FEATURES.md:
// list-detail + rail on landscape, push-inside-pane on portrait, selection kept across tabs.
// Serves the story board from disk via request interception (no server needed).
//
// Usage: ( cd scripts/shots && node fold-interaction.mjs )   — exit code 1 on any failure.
import { chromium } from "playwright";
import { readFile } from "node:fs/promises";
import path from "node:path";
const ROOT = path.resolve(import.meta.dirname, "../../spec/story-board");
const b = await chromium.launch();
const ctx = await b.newContext({ viewport: { width: 1400, height: 1000 } });
await ctx.route("http://story.local/**", async r => {
  const u = new URL(r.request().url());
  try { await r.fulfill({ status: 200, body: await readFile(path.join(ROOT, u.pathname)), contentType: u.pathname.endsWith(".html") ? "text/html" : "text/babel; charset=utf-8" }); }
  catch { await r.fulfill({ status: 404, body: "" }); }
});
const p = await ctx.newPage();
await p.goto("http://story.local/index.html"); await p.waitForTimeout(4000);
let fails = 0;
const check = (name, ok) => { console.log((ok ? "PASS " : "FAIL ") + name); if (!ok) fails++; };
const land = p.locator('[data-dc-slot="paper-inner-landscape"]');
const port = p.locator('[data-dc-slot="paper-inner-portrait"]');
const box = async l => await l.boundingBox();

// Landscape: starts with a01 open (Field Notes headline), list + reader both visible
await land.scrollIntoViewIfNeeded();
check("landscape: reader shows article on load", await land.getByText("On the slow disappearance of the affordance").count() >= 2); // list row + reader h1
check("landscape: rail has 4 destinations", (await Promise.all(["Unread","All","Feeds","Settings"].map(t => land.getByText(t, { exact: true }).count()))).every(n => n >= 1));
// open a different article from the list
await land.locator("h1, div").filter({ hasText: /^Against the algorithm of taste$/ }).first().click();
check("landscape: tapping a row opens it in the reader (h1 present) while list stays", await land.locator("h1", { hasText: "Against the algorithm of taste" }).count() === 1 && await land.getByText("Unread", { exact: true }).count() >= 1 && await land.getByText("9 articles").count() === 1);
// switch to Feeds via rail
await land.getByText("Feeds", { exact: true }).click();
check("landscape: Feeds tab renders category manager (CRAFT header, no list subtitle)", await land.getByText("CRAFT", { exact: false }).count() >= 1 && await land.getByText("9 articles").count() === 0);
// back to Unread: selection retained
await land.getByText("Unread", { exact: true }).click();
check("landscape: selection retained after tab round-trip", await land.locator("h1", { hasText: "Against the algorithm of taste" }).count() === 1);

// Portrait: starts on list; tap → reader w/ back; back returns to list
await port.scrollIntoViewIfNeeded();
check("portrait: starts on list (no reader h1)", await port.locator("h1", { hasText: "Against the algorithm of taste" }).count() === 0 && await port.getByText("9 articles").count() === 1);
await port.locator("div").filter({ hasText: /^Against the algorithm of taste$/ }).first().click();
check("portrait: tap opens reader with back chevron, list hidden", await port.getByText("‹ Cold Take").count() === 1 && await port.getByText("9 articles").count() === 0);
await port.getByText("‹ Cold Take").click();
check("portrait: back returns to list", await port.getByText("9 articles").count() === 1);
// rail tap closes reader
await port.locator("div").filter({ hasText: /^Against the algorithm of taste$/ }).first().click();
await port.getByText("Settings", { exact: true }).click();
check("portrait: rail tap while reader open switches to Settings", await port.getByText("Signed in as admin").count() === 1);
await b.close();
process.exit(fails ? 1 : 0);
