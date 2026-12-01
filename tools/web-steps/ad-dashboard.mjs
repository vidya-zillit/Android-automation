// Web step of the Android AD Dashboard suite (tests/AdDashboardTest.java) that the iOS kit's web-steps.js doesn't have:
// the web Register as the web login (A) lists named artistes — AAD-24 checks the row Android's CSV agency upload made
// (web AD-39). Read only: the row stays (user, 22 Nov: "Write it, keep the rows"). Helpers from the web AD kit
// (zillit_web/e2e/ad-dashboard/ad.js, project Account Hub Test). Run through WebSteps with kit "ad-dashboard" (its iOS
// web-steps.js loads ad.js first).
import { findArtiste, onboardingWord } from '../../../zillit_web/e2e/ad-dashboard/ad.js'

/** For each name: { name, listed, status (Verified / Pending / Draft / Blocked or ''), row (its text) }. */
export async function registerRows(page, names) {
  const out = []
  for (const name of names || []) {
    const row = await findArtiste(page, name)
    out.push({ name, listed: Boolean(row), status: row ? onboardingWord(row) : '', row: row.slice(0, 300) })
  }
  return out
}
