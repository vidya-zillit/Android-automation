// Web step of the Android Account Hub suite (tests/AccountHubTest.java) that the iOS kit's web-steps.js doesn't
// have: the web accountant verifies a crew user's vendor (Android has no "Mark Verified"), with the web Vendors
// kit's own helpers (zillit_web/e2e/vendors/vn.js, project Account Hub Test). Only the suite's own vendors
// ("e2e Android Vendor … <run>") are passed here; the suite deletes them afterwards.
import { badge, markVerified, openVendors, search } from '../../../zillit_web/e2e/vendors/vn.js'

/** Account Hub → Vendors → the vendor → Mark Verified. Returns { said (error toast or ''), badge }. */
export async function verifyVendor(page, name) {
  await openVendors(page, 'a')
  await search(page, name)
  const before = await badge(page, name)
  if (!before) throw new Error(`the web Vendors list doesn't show "${name}"`)
  const said = before === 'Verified' ? 'already Verified' : await markVerified(page, name)
  await openVendors(page, 'a')
  await search(page, name)
  return { before, said, badge: await badge(page, name) }
}
