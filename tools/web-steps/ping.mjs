// A read-only web step for checking the warm web-step server (run.mjs --serve): who the web login is, which project it
// is in, and where the page is. Reads the web app's page only.
export async function whereAmI(page) {
  const { whoIsLoggedIn } = await import('../../../zillit_web/e2e/profiles.js')
  const who = await whoIsLoggedIn(page).catch(() => null)
  return { who: who?.fullName || '', project: who?.projectName || '', path: new URL(page.url()).pathname }
}
