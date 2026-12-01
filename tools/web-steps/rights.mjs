// Permission-grid steps for the Android suites (web, as the QA Agents web login): read, set and put
// back a user's Viewing / Download / Posting on a tool, tolerating project admins (who have no grid
// row: full rights, nothing to set). The project comes from the kit's own web-steps.js, which
// run.mjs loads first (it points the web helpers at Account Hub Test).
import { readToolRights, setToolRight } from '../../../zillit_web/e2e/ah-shared.js'

/** The user's rights on the tool, or null when they have no grid row (a project admin). */
export async function snapshot(page, who, tools) {
  try {
    return await readToolRights(page, who, tools)
  } catch {
    // 26 Nov: the grid's error page ("There's a problem, Please try again.") read as "no row" (an admin), so a SEED set
    // nothing and its SWEEP had nothing to put back. One reload and one more read; still failing, it's an error, not admin.
    const text = await page.locator('body').innerText({ timeout: 3_000 }).catch(() => '')
    if (!/there['’]s a problem/i.test(text)) return null
    await page.reload({ waitUntil: 'domcontentloaded' }).catch(() => {})
    await page.waitForLoadState('networkidle', { timeout: 20_000 }).catch(() => {})
    try {
      return await readToolRights(page, who, tools)
    } catch (e) {
      throw new Error(`the Permission grid showed "There's a problem" twice (reloaded once) reading ${who?.name || who}: ${String(e?.message || e).split('\n')[0]}`)
    }
  }
}

/**
 * plans: [{ who, tools, set: { Viewing: true, Posting: false } }]. Sets each box that differs and
 * returns [{ who, tools, before, after }] (before = null → admin, left alone) — the record a SWEEP
 * hands back to restore().
 */
export async function seed(page, plans) {
  const out = []
  for (const p of plans) {
    const before = await snapshot(page, p.who, p.tools)
    if (before) {
      // Viewing first: turning it on drags Download along; Posting needs Viewing.
      for (const kind of ['Viewing', 'Download', 'Posting']) {
        if (kind in (p.set || {}) && Boolean(before[kind]) !== Boolean(p.set[kind])) {
          await setToolRight(page, p.who, kind, Boolean(p.set[kind]), p.tools)
        }
      }
    }
    out.push({ who: p.who, tools: p.tools, before, after: before ? await snapshot(page, p.who, p.tools) : null })
  }
  return out
}

/** records: what seed() returned. Puts each box back as `before` says (Posting first, Viewing last). */
export async function restore(page, records) {
  const out = []
  for (const r of records || []) {
    if (!r?.before) {
      out.push({ who: r?.who, said: 'admin / no grid row — nothing to put back' })
      continue
    }
    const now = await snapshot(page, r.who, r.tools)
    if (!now) {
      out.push({ who: r.who, said: 'no grid row now' })
      continue
    }
    for (const kind of ['Posting', 'Download', 'Viewing']) {
      if (r.before[kind] !== null && r.before[kind] !== undefined && Boolean(now[kind]) !== Boolean(r.before[kind])) {
        await setToolRight(page, r.who, kind, Boolean(r.before[kind]), r.tools)
      }
    }
    out.push({ who: r.who, before: r.before, now: await snapshot(page, r.who, r.tools) })
  }
  return out
}
