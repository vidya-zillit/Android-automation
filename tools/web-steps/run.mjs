#!/usr/bin/env node
// Runs web steps for the Android suites: the accountant / admin steps that only the web app has
// (rights in the permission grid, approval levels, Ready to Collect, audit, posting, top-ups,
// invoice Accept, …). The user, 21 Nov: "accountant side will always be on web side. android will
// do its own step" — the Android suites act as the crew-side users on the devices, and the web
// login does the rest, exactly as the iOS kits do.
//
// It reuses the iOS kits' own web steps (~/Documents/zillit/ios-e2e/<kit>/web-steps.js, which wrap
// the web kits' helpers in zillit_web/e2e) and opens the web with ios-e2e/shared/web.js (the QA
// Agents web profile in IOS_WEB_PROFILE, logged in; nothing reads or copies its tokens).
//
//   node tools/web-steps/run.mjs <request.json> <result.json>
//
// request: { "iosDir": "…/ios-e2e", "kit": "cash-expenses", "shot": "build/screenshots/…png",
//            "steps": [ { "fn": "ensureViewing", "args": [{ "name": "…", "designation": "…" }],
//                         "page": true, "module": "shared/web-admin.js" } ] }
//   - page (default true): the step is called as fn(page, ...args); false → fn(...args)
//   - module (optional): a file under iosDir (e.g. shared/web-admin.js), or "./<file>.mjs" in this folder,
//     to take fn from instead of <kit>/web-steps.js
// result:  { "ok": true, "results": [ … ] } or { "ok": false, "step": "fn", "error": "…", "page": "<web text>" }
import { readFileSync, writeFileSync, mkdirSync, readdirSync, statSync, readlinkSync, renameSync, existsSync } from 'node:fs'
import { basename, dirname, join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

//   node tools/web-steps/run.mjs --serve <queue dir>
// The warm mode (the user, via the parent session, 25 Nov ~01:30: phones idled while every web step launched and closed
// Chrome): one long-lived process per kit run keeps ONE browser context open on the login it got, inside the project, and
// runs each request dropped in <queue dir> as <id>.req.json, answering in <id>.out.json (same shapes as above). It closes
// the browser and exits when <queue dir>/stop appears, when the test JVM (WEB_SERVER_PARENT) is gone, or after 15 idle
// minutes, so the login is free between kits. A request whose notAs names the warm login's person is answered
// { ok: false, fallback: true } and the Java side runs it the one-shot way.
const [arg1, arg2] = process.argv.slice(2)
const serveDir = arg1 === '--serve' ? arg2 || '' : ''
const reqPath = serveDir ? '' : arg1
const outPath = serveDir ? '' : arg2
if (!serveDir && (!reqPath || !outPath)) {
  console.error('usage: node tools/web-steps/run.mjs <request.json> <result.json> | --serve <queue dir>')
  process.exit(2)
}
let req = serveDir ? { steps: [] } : JSON.parse(readFileSync(reqPath, 'utf8'))
let out = { ok: false, kit: req.kit, results: [] }
// "./x.mjs" = a step module of this repo (tools/web-steps/x.mjs, for steps the iOS kits don't have);
// anything else is a path under ios-e2e.
const here = dirname(fileURLToPath(import.meta.url))
// The QA Agents profile the Java side chose (web-1); its folder is where helpers look for "the other logins"
// (crew-deal.mjs approveEverywhere, timecard.mjs openOtherLogin), never the folder of an extra login.
const QA_PROFILE = process.env.IOS_WEB_PROFILE || ''
process.env.ANDROID_QA_PROFILES_DIR = QA_PROFILE ? dirname(QA_PROFILE) : ''
const load = (rel) => import(pathToFileURL(rel.startsWith('./') ? join(here, rel) : join(req.iosDir, rel)).href)

/** JSON-safe copy of a step's return value (drops functions, Playwright handles and cycles). */
function plain(v, depth = 0, seen = new WeakSet()) {
  if (v === null || v === undefined) return null
  if (['string', 'number', 'boolean'].includes(typeof v)) return v
  if (typeof v !== 'object' || depth > 6) return String(v)
  // Only an object on the CURRENT path is a cycle. 25 Nov 03:10: a step returning { before, after: before } (nothing to
  // change) came back with after = "[cycle]", which failed Invoices' SEED ("user1 has no Viewing").
  if (seen.has(v)) return '[cycle]'
  seen.add(v)
  try {
    if (Array.isArray(v)) return v.map((x) => plain(x, depth + 1, seen))
    const proto = Object.getPrototypeOf(v)
    if (proto !== Object.prototype && proto !== null) return String(v)
    const o = {}
    for (const [k, x] of Object.entries(v)) if (typeof x !== 'function') o[k] = plain(x, depth + 1, seen)
    return o
  } finally {
    seen.delete(v)
  }
}

/**
 * Puts the web login inside the QA project before any step. The web kits' gotoApp only switches project when one is
 * already saved for the login, so a login sitting on All Projects with none saved never gets in (23 Nov, web-2: the
 * Permission grid "showed no Search box and no user rows" on https://dev.zillit.com/projects). Uses the web kits' own
 * switchProject (through the side menu / the project list, as a user does).
 */
async function enterHomeProject(page) {
  const name = process.env.ZILLIT_PROJECT || 'Account Hub Test'
  const { target } = await import('../../../zillit_web/e2e/env.js')
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const { switchProject } = await import('../../../zillit_web/e2e/deal-memo/project.js')
  if (!/^https?:/.test(page.url())) await page.goto(new URL('/home', target.baseURL).href, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(3_000)
  const now = (await whoIsLoggedIn(page).catch(() => null))?.projectName
  if (now === name && !/\/projects\/?$/.test(new URL(page.url()).pathname)) return
  console.log(`web: entering "${name}" (the login is ${now ? `in "${now}"` : 'on no project'} at ${new URL(page.url()).pathname})`)
  await switchProject(page, 'web', name)
}

// No fixed web login (user, 23 Nov: "do not put static user, check for all users whoever is admin let them do it"):
// every signed-in web profile next to the chosen one (qa-agents/data/profiles/*) is a candidate, the chosen one first,
// and the first that can open the Permission grid (an admin page) in the project does the steps. Each profile's answer
// is remembered for 10 minutes. A profile that is open elsewhere (an iOS run holds it) is waited for, up to 10 minutes.
const adminCacheFile = (agent) => join(here, '..', '..', 'build', 'web-steps', `.admin-${String(agent).replace(/[^\w-]/g, '_')}.json`)
function adminCache(agent) {
  try {
    const c = JSON.parse(readFileSync(adminCacheFile(agent), 'utf8'))
    return Date.now() - c.at < 10 * 60_000 ? c : null
  } catch {
    return null
  }
}
function saveAdminCache(agent, c) {
  try {
    mkdirSync(dirname(adminCacheFile(agent)), { recursive: true })
    writeFileSync(adminCacheFile(agent), JSON.stringify({ ...c, at: Date.now() }))
  } catch {}
}
/** Can this page's web login open the Permission grid in the project? { ok, who, at }. */
async function adminCheck(page) {
  const { target } = await import('../../../zillit_web/e2e/env.js')
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const who = (await whoIsLoggedIn(page).catch(() => null))?.fullName || '?'
  await page.goto(new URL('/film-tools/permission-grid', target.baseURL).href, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(8_000)
  const at = new URL(page.url()).pathname
  const ok = /permission-grid/.test(at)
  if (ok) {
    await page.goto(new URL('/home', target.baseURL).href, { waitUntil: 'domcontentloaded' }).catch(() => {})
    await page.waitForTimeout(2_000)
  }
  return { ok, who, at }
}
/** The web's error page is showing: "There's a problem, Please try again." with Try Again / Proceed / Back. */
async function problemPage(page) {
  const text = await page.locator('body').innerText({ timeout: 3_000 }).catch(() => '')
  return /there['’]s a problem/i.test(text)
}

/** The failed step was on the Permission grid (its URL, or the step's own error names it). */
function gridStep(page, error) {
  let url = ''
  try {
    url = page.url()
  } catch {}
  return /permission-grid/i.test(url) || /permission grid/i.test(String(error?.message || error))
}

/**
 * The web login is signed out: no user in the page's storage, or the login / QR page is showing (a server-side sign-out,
 * or a token that expired). The page should be on the app (/home) when this is asked.
 */
async function signedOut(page) {
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const who = await whoIsLoggedIn(page).catch(() => null)
  if (who?.userId) return false
  let path = ''
  try {
    path = new URL(page.url()).pathname
  } catch {}
  const text = await page.locator('body').innerText({ timeout: 3_000 }).catch(() => '')
  return !who || /\/(login|signin|sign-in)\b/i.test(path) || /scan (the |this )?qr|log ?in with|sign in to/i.test(text)
}

/** Opens a profile and puts it on /home; when it reads signed out, closes it and opens it fresh once. { opened, out }. */
async function openSignedIn(web, agent) {
  const { target } = await import('../../../zillit_web/e2e/env.js')
  for (let attempt = 0; attempt < 2; attempt++) {
    const opened = await web.openWeb()
    await opened.page.goto(new URL('/home', target.baseURL).href, { waitUntil: 'domcontentloaded' }).catch(() => {})
    await opened.page.waitForTimeout(attempt ? 6_000 : 3_000)
    if (!(await signedOut(opened.page))) return { opened, out: false }
    await opened.context.close().catch(() => {})
    console.log(`web: ${agent} reads signed out (${attempt ? 'again after a fresh relaunch' : 'login page'})${attempt ? '' : ' — relaunching the profile fresh once'}`)
  }
  return { opened: null, out: true }
}

/**
 * The candidate profiles. The QA Agents folder is the one the Java side set in IOS_WEB_PROFILE at start (QA_PROFILE):
 * openAdminWeb overwrites IOS_WEB_PROFILE with each profile it tries, and the web kits' profile "a" lives in another
 * folder whose other profiles were never approved for this suite, so "the others" are always QA_PROFILE's neighbours.
 *
 * Order (the user, via the parent session, 25 Nov ~01:30, "Yes, split them"): the extra login first
 * (build/web-steps/extra-profiles.json, written by the user: the web kits' Rudra login), so web-1 is left to iOS; then
 * web-1 (QA_PROFILE) only when the extra one's lock is held; then the other QA Agents profiles. An extra login is only
 * opened by Playwright to log in (its Chrome lock checked like web-1's); nothing inside it is read, copied or printed.
 */
function candidateProfiles() {
  const chosen = QA_PROFILE
  const dir = chosen ? dirname(chosen) : ''
  let others = []
  try {
    others = dir ? readdirSync(dir).filter((n) => !n.startsWith('.')).map((n) => join(dir, n)).filter((d) => d !== chosen && statSync(d).isDirectory()) : []
  } catch {}
  // Extra logins: ZILLIT_EXTRA_WEB_PROFILES (colon-separated folders, e.g. from config/local.env) and/or
  // build/web-steps/extra-profiles.json (["<folder>", …]; note "gradle clean" deletes build/).
  let extra = String(process.env.ZILLIT_EXTRA_WEB_PROFILES || '').split(':').map((d) => d.trim()).filter(Boolean)
  try {
    extra = extra.concat(JSON.parse(readFileSync(join(here, '..', '..', 'build', 'web-steps', 'extra-profiles.json'), 'utf8')).filter((d) => typeof d === 'string'))
  } catch {}
  return [...new Set([...extra, chosen, ...others.sort()].filter(Boolean))]
}
/** Whether Chrome's SingletonLock in the profile points at a process that is still running (a stale lock doesn't count). */
function lockedByLiveProcess(dir) {
  try {
    const target = readlinkSync(join(dir, 'SingletonLock'))
    const pid = Number(String(target).split('-').pop())
    if (!pid) return false
    process.kill(pid, 0)
    return true
  } catch {
    return false
  }
}

let usedAgent = ''
/** Opens the web as the first admin profile; returns { context, page, agent }. Throws with what each profile was. */
async function openAdminWeb(web) {
  const seen = []
  // 1 min (parent session, 25 Nov ~00:45: iOS's Time Card web steps can hold web-1; don't wait 10 min, use the other
  // admin profile at once). A profile whose Chrome lock belongs to a live process is skipped without opening it, since
  // openWeb itself would wait up to 10 min on it.
  // ...but when every other profile is known not to be an admin, the busy admin is waited for (up to 10 min): 25 Nov
  // 00:4x, the 1-min limit failed Expense Cards' AEC-04 (web-1 busy with iOS, web-2 not an admin).
  // Only a free profile KNOWN to be an admin counts (25 Nov 01:08: signed-out web-2 / web-3 counted, so SEED / SEED2 gave
  // up after 1 min while web-1 was busy).
  const otherAdmin = () => candidateProfiles().some((d) => !lockedByLiveProcess(d) && adminCache(basename(d))?.ok === true)
  const deadline = Date.now() + 10 * 60_000
  const quick = Date.now() + 60_000
  for (;;) {
    let busy = false
    seen.length = 0
    for (const dir of candidateProfiles()) {
      const agent = basename(dir)
      const cached = adminCache(agent)
      // A login that is the person the steps act on (req.notAs, e.g. user1's own card or claim) never does them: self-
      // approval rules could change the result (parent session, 25 Nov, when Nothing Phone / web-3 was made an admin).
      if (cached?.who && (req.notAs || []).includes(cached.who)) {
        seen.push(`${agent} ("${cached.who}") acts on its own records here, so not used`)
        continue
      }
      if (cached && cached.ok === false) {
        seen.push(`${agent} ("${cached.who}") isn't an admin / accountant`)
        continue
      }
      if (lockedByLiveProcess(dir)) {
        busy = true
        seen.push(`${agent} is open elsewhere (busy)`)
        continue
      }
      process.env.IOS_WEB_PROFILE = dir
      process.env.IOS_WEB_AGENT = agent
      let opened
      try {
        const r = await openSignedIn(web, agent)
        if (r.out) {
          // Signed out isn't "not an admin": nothing is cached, so it's tried again once it's signed in.
          seen.push(`${agent} is signed out (the login page, also after a fresh relaunch) — sign it in from QA Agents → Agents`)
          continue
        }
        opened = r.opened
      } catch (e) {
        const msg = String(e?.message || e)
        if (/open in another browser|ProcessSingleton|SingletonLock|already in use/i.test(msg)) {
          busy = true
          seen.push(`${agent} is open elsewhere (busy)`)
        } else {
          seen.push(`${agent} couldn't open: ${msg.split('\n')[0]}`)
        }
        continue
      }
      try {
        await enterHomeProject(opened.page)
        const check = cached?.ok ? cached : await adminCheck(opened.page)
        if (!cached) saveAdminCache(agent, check)
        if (check.ok && (req.notAs || []).includes(check.who)) {
          seen.push(`${agent} ("${check.who}") acts on its own records here, so not used`)
          await opened.context.close().catch(() => {})
          continue
        }
        if (check.ok) {
          console.log(`web: using ${agent} ("${check.who}") — an admin / accountant login`)
          usedAgent = `${agent} (${check.who})`
          return { ...opened, agent, who: check.who }
        }
        seen.push(`${agent} ("${check.who}") isn't an admin / accountant (the Permission grid sent it to ${check.at})`)
      } catch (e) {
        seen.push(`${agent}: ${String(e?.message || e).split('\n')[0]}`)
      }
      await opened.context.close().catch(() => {})
    }
    if (!busy || Date.now() > deadline || (Date.now() > quick && otherAdmin())) break
    console.log(`web: no admin web login free yet (${seen.join('; ')}) — waiting 20 s`)
    await new Promise((r) => setTimeout(r, 20_000))
  }
  throw new Error(`no admin / accountant web login for ${process.env.ZILLIT_PROJECT || 'Account Hub Test'}: ${seen.join('; ')}. `
    + 'Sign a web agent in as an admin / accountant (QA Agents → Agents), or free the busy one, then re-run')
}

/**
 * The web kits' gotoApp notes a slow start-up, or a "There's a problem, Please try again." it pressed Try Again on, with
 * test.info().annotations. Outside a Playwright test that throws "test.info() can only be called while test is
 * running", which failed the step (24 Nov, AIN-09: the web had a hiccup and the note threw instead of the retry
 * going on). So each web kit's `test.info` is wrapped: inside a test it is unchanged, and outside one the notes go to
 * this log. A kit's fixtures.js only sets E2E_RUN_DIR when imported (after the step's own kit has set it).
 */
const OUTSIDE_TEST = {
  annotations: { push: (...a) => a.forEach((x) => console.log(`web note: ${x?.type || ''}: ${x?.description || ''}`)) },
  attach: async () => {},
  attachments: [],
  outputPath: (...p) => join(here, '..', '..', 'build', 'web-steps', ...p),
}
let infoQuieted = false
async function quietTestInfo() {
  if (infoQuieted) return
  infoQuieted = true
  const e2e = join(here, '..', '..', '..', 'zillit_web', 'e2e')
  let dirs = []
  try {
    dirs = readdirSync(e2e).filter((d) => {
      try {
        return statSync(join(e2e, d, 'fixtures.js')).isFile()
      } catch {
        return false
      }
    })
  } catch {}
  for (const d of dirs) {
    try {
      const { test } = await import(pathToFileURL(join(e2e, d, 'fixtures.js')).href)
      if (!test || typeof test.info !== 'function' || test.info.__outsideTest) continue
      const inside = test.info
      const wrapped = () => {
        try {
          return inside()
        } catch {
          return OUTSIDE_TEST
        }
      }
      wrapped.__outsideTest = true
      test.info = wrapped
    } catch {}
  }
}

let context
let page
let currentWho = ''
/** A warm page back on /home inside the project, as a fresh open leaves it (steps start from there). */
async function freshHome(p) {
  const { target } = await import('../../../zillit_web/e2e/env.js')
  await p.goto(new URL('/home', target.baseURL).href, { waitUntil: 'domcontentloaded' })
  await enterHomeProject(p)
}
/** Runs `req` into `out` on the open login (warm) or a newly opened one; the context stays open for the caller. */
async function runRequest() {
  let relaunched = false
  for (;;) {
    try {
      // The kit's iOS web-steps.js (optional when every step names its own module).
      let kitSteps = null
      let kitError = null
      try {
        kitSteps = await load(join(req.kit, 'web-steps.js'))
      } catch (e) {
        kitError = e
      }
      await quietTestInfo() // after the kit's own steps load (they set E2E_RUN_DIR), before any web page opens
      if ((req.steps || []).some((s) => s.page !== false)) {
        let warm = false
        if (page && !page.isClosed()) {
          try {
            await freshHome(page)
            warm = true
          } catch (e) {
            console.log(`web: the warm login didn't come back to /home (${String(e?.message || e).split('\n')[0]}) — opening it again`)
            await context?.close().catch(() => {})
            context = undefined
            page = undefined
          }
        }
        if (!warm) {
          const web = await load(join('shared', 'web.js'))
          ;({ context, page, who: currentWho } = await openAdminWeb(web))
        }
      }
      out.results = []
      for (const s of req.steps || []) {
        out.step = s.fn
        if (!s.module && !kitSteps) throw kitError || new Error(`no ${req.kit}/web-steps.js`)
        const mod = s.module ? await load(s.module) : kitSteps
        await quietTestInfo()
        const fn = mod[s.fn]
        if (typeof fn !== 'function') throw new Error(`${s.module || `${req.kit}/web-steps.js`} has no web step "${s.fn}"`)
        const args = s.args || []
        let r
        try {
          r = s.page === false ? await fn(...args) : await fn(page, ...args)
        } catch (stepError) {
          // 26 Nov (SA SEED, 25 Nov 18:38): the Permission grid came up as the web's error page ("There's a problem,
          // Please try again.") and ensureViewing timed out on it. One reload of the page and one more try of the step,
          // only for that page on a Permission-grid step (they read a row and set it to a target, so a second try is safe).
          if (s.page === false || !page || !(await problemPage(page)) || !gridStep(page, stepError)) throw stepError
          console.log(`web: step "${s.fn}" hit "There's a problem" on ${page.url()} — reloading and trying the step once more`)
          await page.reload({ waitUntil: 'domcontentloaded' }).catch(() => {})
          await page.waitForLoadState('networkidle', { timeout: 20_000 }).catch(() => {})
          r = await fn(page, ...args)
        }
        out.results.push(plain(r))
        console.log(`web step ${s.fn} → ${JSON.stringify(plain(r)).slice(0, 300)}`)
      }
      out.ok = true
      delete out.step
      return
    } catch (error) {
      // A web login that was signed out mid-step (it landed on the login / QR page): the profile is relaunched fresh and
      // the steps run once more (parent session, 24 Nov).
      if (!relaunched && page && (await signedOut(page).catch(() => false))) {
        relaunched = true
        console.log(`web: step "${out.step}" landed on the login page — relaunching the profile fresh and running the steps once more`)
        await context?.close().catch(() => {})
        context = undefined
        page = undefined
        continue
      }
      out.error = String(error?.message || error).split('\n').slice(0, 8).join('\n')
      try {
        if (page) out.page = (await page.locator('body').innerText({ timeout: 5_000 })).replace(/\s+/g, ' ').slice(0, 1_000)
      } catch {}
      try {
        if (page && req.shot) {
          mkdirSync(dirname(req.shot), { recursive: true })
          await page.screenshot({ path: req.shot, fullPage: false })
        }
      } catch {}
      return
    }
  }
}

if (!serveDir) {
  await runRequest()
  await context?.close().catch(() => {})
  if (usedAgent) out.agent = usedAgent
  writeFileSync(outPath, JSON.stringify(out, null, 2))
  process.exit(out.ok ? 0 : 1)
}

// --serve: one warm login for the whole kit run.
const alive = (pid) => {
  try {
    process.kill(pid, 0)
    return true
  } catch {
    return false
  }
}
const parentPid = Number(process.env.WEB_SERVER_PARENT || 0)
mkdirSync(serveDir, { recursive: true })
writeFileSync(join(serveDir, 'server.pid'), String(process.pid))
console.log(`web server: ready in ${serveDir} (test JVM ${parentPid || 'unknown'})`)
let lastAt = Date.now()
for (;;) {
  if (parentPid && !alive(parentPid)) {
    console.log('web server: the test JVM is gone — closing the browser')
    break
  }
  if (existsSync(join(serveDir, 'stop'))) {
    console.log('web server: stop asked (kit run over) — closing the browser')
    break
  }
  if (Date.now() - lastAt > 15 * 60_000) {
    console.log('web server: idle 15 min — closing the browser')
    break
  }
  const next = readdirSync(serveDir).filter((n) => n.endsWith('.req.json')).sort()[0]
  if (!next) {
    await new Promise((r) => setTimeout(r, 250))
    continue
  }
  const id = next.slice(0, -'.req.json'.length)
  const taken = join(serveDir, `${id}.taken.json`)
  try {
    renameSync(join(serveDir, next), taken)
  } catch {
    continue
  }
  const started = Date.now()
  try {
    req = JSON.parse(readFileSync(taken, 'utf8'))
  } catch (e) {
    req = { steps: [] }
  }
  out = { ok: false, kit: req.kit, results: [] }
  console.log(`web server: ${id} (${req.kit}: ${(req.steps || []).map((s) => s.fn).join(', ')})`)
  if (currentWho && page && !page.isClosed() && (req.notAs || []).includes(currentWho)) {
    out.fallback = true
    out.error = `the warm web login (${usedAgent}) is the person these steps act on`
  } else {
    await runRequest()
  }
  if (usedAgent) out.agent = usedAgent
  out.ms = Date.now() - started
  const tmp = join(serveDir, `${id}.out.tmp`)
  writeFileSync(tmp, JSON.stringify(out, null, 2))
  renameSync(tmp, join(serveDir, `${id}.out.json`))
  console.log(`web server: ${id} ${out.ok ? 'ok' : out.fallback ? 'handed back' : `failed at ${out.step}`} in ${Math.round(out.ms / 1000)} s`)
  lastAt = Date.now()
}
await context?.close().catch(() => {})
process.exit(0)
