// Web steps of the Android Asset Register suite (tests/AssetRegisterTest.java) that the iOS kit's web-steps.js
// doesn't have: the register as the web accountant lists it (read only), and the accountant setting Keep / Sell
// on one line (AAR-05, put back by the suite's SWEEP). Helpers from the web asset-register kit
// (zillit_web/e2e/asset-register/ar.js, project Account Hub Test). Rights use ./rights.mjs.
import { categoryCard, headerSave, live, openRegister, search, squash } from '../../../zillit_web/e2e/asset-register/ar.js'

const esc = (s) => String(s).replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const rowOf = (page, desc) => page.locator('.row.row-grid')
  .filter({ has: page.locator('.nm', { hasText: new RegExp(`^\\s*${esc(desc)}\\s*$`, 'i') }) }).first()

/** The line's Keep / Sell as its register row shows it ('' when neither). */
async function rowCategory(page, desc) {
  const cells = (await rowOf(page, desc).locator('.cell').allInnerTexts().catch(() => [])).map(squash)
  const asset = (cells[1] || '').replace(new RegExp(esc(desc), 'i'), ' ')
  return /\bKeep\b/i.test(asset) ? 'Keep' : /\bSell\b/i.test(asset) ? 'Sell' : ''
}

/** The web accountant's register: every listed line's description (upper-cased) and the header "N assets · £X". */
export async function registerRows(page) {
  await openRegister(page, 'a')
  const names = (await page.locator('.row.row-grid .nm').allTextContents().catch(() => [])).map((t) => squash(t).toUpperCase()).filter(Boolean)
  const header = squash(await page.getByText(/^\d+ assets? · /).first().innerText().catch(() => ''))
  return { names, header }
}

/**
 * The accountant sets `category` ("Keep" / "Sell") on the line `desc` and saves (the header Save). Returns
 * { before, after } as the row reads them. Throws with what the web showed when the line isn't listed or the
 * save doesn't stick.
 */
export async function setCategory(page, desc, category) {
  await openRegister(page, 'a')
  await search(page, desc)
  if (!(await rowOf(page, desc).count())) throw new Error(`the web register doesn't list "${desc}"`)
  const before = await rowCategory(page, desc)
  if (before === category) return { before, after: before, said: 'already set' }
  await rowOf(page, desc).click()
  await page.getByTitle('Back to Asset Register').waitFor({ timeout: 15_000 })
  await live(page, async () => !(await page.getByText('Loading…', { exact: true }).count()), 15)
  await page.waitForTimeout(800)
  await categoryCard(page, category).click()
  await page.waitForTimeout(500)
  const save = headerSave(page)
  if (/^Save$/.test(squash(await save.innerText().catch(() => '')))) await save.click()
  await live(page, async () => /^Saved$/.test(squash(await save.innerText().catch(() => ''))), 20)
  await page.getByTitle('Back to Asset Register').click()
  await page.waitForTimeout(1_000)
  await openRegister(page, 'a')
  await search(page, desc)
  const after = await rowCategory(page, desc)
  if (after !== category) throw new Error(`"${desc}" reads "${after || 'no category'}" after saving ${category}`)
  return { before, after }
}
