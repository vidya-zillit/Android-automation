// Web steps that change a phone user's department / designation for a few cases and put it back, as the web kits' roles.js
// ensureUsers / restoreUsers do (User Management → "Change Profile", by a web admin). Used where a case needs a role the
// two phones' users don't have. The Expense Cards coordinator (AEC-30…33) must be in the card holder's department, so
// user2 is moved there for those cases (parent session, 24 Nov: nothing parked, a third phone only as the last resort).
//
//   moveProfile(page, who, to)      → { before, after, said }: who's department / designation → `to` ({ department, designation })
//   putProfileBack(page, who, was)  → { after, said }: back to `was` (moveProfile's `before`), whatever they are now
import { changeProfile } from '../../../zillit_web/e2e/roles.js'
import { gotoApp } from '../../../zillit_web/e2e/ad-dashboard/fixtures.js'
import { profileOf } from './sa-artiste.mjs'

const same = (a, b) => String(a || '').trim().toLowerCase() === String(b || '').trim().toLowerCase()

export async function moveProfile(page, who, to) {
  const before = await profileOf(page, { name: who.name })
  if (same(before.department, to.department) && same(before.designation, to.designation)) return { before, after: before, said: 'already there' }
  const said = await changeProfile(page, gotoApp, 'a', { name: who.name, designation: before.designation }, to)
  const after = await profileOf(page, { name: who.name })
  if (!same(after.department, to.department)) throw new Error(`${who.name} is still "${after.department} · ${after.designation}" after Change Profile → ${to.department} · ${to.designation} ("${said}")`)
  return { before, after, said }
}

export async function putProfileBack(page, who, was) {
  if (!was?.department || !was?.designation) return { after: null, said: 'nothing recorded' }
  const now = await profileOf(page, { name: who.name })
  if (same(now.department, was.department) && same(now.designation, was.designation)) return { after: now, said: 'already back' }
  const said = await changeProfile(page, gotoApp, 'a', { name: who.name, designation: now.designation }, was)
  const after = await profileOf(page, { name: who.name })
  if (!same(after.department, was.department)) throw new Error(`${who.name} is "${after.department} · ${after.designation}", not back to "${was.department} · ${was.designation}" ("${said}")`)
  return { after, said }
}

/**
 * A user's project-admin switch (User Management), as the web kits' roles.js setAdmin. A project admin's Permission grid
 * row is locked (every right on), so a kit that needs that user as a viewer without Posting turns the switch off for its
 * run and back on in its SWEEP (Talent Deals, 24 Nov: user2 is an admin). { before, said }: before = was the switch on.
 */
export async function setAdminOf(page, who, on) {
  const { setAdmin } = await import('../../../zillit_web/e2e/roles.js')
  const said = await setAdmin(page, gotoApp, 'a', { name: who.name, designation: who.designation }, on)
  return { before: said === 'already' ? on : !on, said }
}
