// Read-only web step of the Android Crew DOOD suite (tests/CrewDoodTest.java): what the web Crew DOOD loads —
// the deals, the crew list and the project calendar — summed up per person, so the device cases can check the
// Android list and a person's day codes against the same rules the web kit checks (zillit_web/e2e/crew-dood,
// CD-03 … CD-11). Nothing is changed. Run through WebSteps with kit "crew-dood": that kit's iOS web-steps.js
// loads the invoices kit's helpers first, which point `go` at project Account Hub Test.
import { go } from '../../../zillit_web/e2e/ah-shared.js'

const BOOKED = new Set(['active', 'deactivated'])
const key = (ms) => new Date(ms).toISOString().slice(0, 10)
const toMs = (v) => {
  if (v === null || v === undefined || v === '') return null
  if (typeof v === 'number') return v
  const n = Number(v)
  if (!Number.isNaN(n)) return n
  const t = Date.parse(String(v))
  return Number.isNaN(t) ? null : t
}
const dayKey = (v) => {
  if (typeof v === 'string' && /^\d{4}-\d{2}-\d{2}/.test(v)) return v.slice(0, 10)
  const ms = toMs(v)
  return ms === null ? null : key(ms)
}
const text = (v) => (v === null || v === undefined ? '' : String(v).trim())

/**
 * Opens /film-tools/crew-dood as the web login and returns
 * { calendar: { weeklyOff: [0-6, 0 = Sunday], holidays: [{ date, name }], saved },
 *   crew: [{ dept, people: [{ userId, name }] }]   (the crew list's order, a department under several units merged
 *                                                   into its first appearance, a person listed twice kept once),
 *   people: [{ key, userId, name, inCrewList, deals: [{ status, booked, start, end, endDate, lastPayDay, ref }] }] }
 * Dates are UTC days "yyyy-mm-dd"; `end` is the booked finish (the last pay day when it is earlier than the end
 * date), null when open-ended.
 */
export async function doodData(page) {
  const data = {}
  const grab = (k, re) => page
    .waitForResponse((r) => re.test(r.url()) && r.request().method() === 'GET', { timeout: 90_000 })
    .then((r) => r.json())
    .then((j) => {
      data[k] = j
    })
    .catch(() => {})
  const waits = [
    grab('deals', /\/deal-memo\/deals(\?|$)/),
    grab('crewList', /\/crewlist\/list/),
    grab('calendar', /\/crew-dood\/calendar/),
  ]
  await go(page, '/film-tools/crew-dood', 'a')
  await Promise.race([Promise.all(waits), page.waitForTimeout(90_000)])
  if (!data.deals || !data.crewList) {
    throw new Error(`the web Crew DOOD didn't load its ${!data.deals ? 'deals' : 'crew list'} within 90 s`)
  }

  const cal = data.calendar?.status === 1 ? data.calendar.data : null
  const calendar = {
    weeklyOff: Array.isArray(cal?.weekly_off) ? cal.weekly_off.map(Number) : [0, 6],
    holidays: (cal?.holidays || []).map((h) => ({ date: dayKey(h?.date), name: text(h?.name) })).filter((h) => h.date),
    saved: Boolean(cal),
  }

  const units = Array.isArray(data.crewList?.data) ? data.crewList.data : []
  const byDept = new Map()
  const seen = new Set()
  const nameOfUser = new Map()
  for (const unit of units) {
    for (const dept of unit?.departments || []) {
      const k = text(dept?.department_id ?? dept?._id ?? dept?.department_name)
      if (!k) continue
      if (!byDept.has(k)) byDept.set(k, { dept: text(dept?.department_name), people: [] })
      for (const u of dept?.users || []) {
        const id = text(u?.user_id)
        if (id && seen.has(id)) continue
        if (id) seen.add(id)
        const name = text(u?.full_name)
        byDept.get(k).people.push({ userId: id, name })
        if (id && !nameOfUser.has(id)) nameOfUser.set(id, name)
      }
    }
  }
  const crew = [...byDept.values()]

  const deals = Array.isArray(data.deals?.data) ? data.deals.data : Array.isArray(data.deals) ? data.deals : []
  const people = new Map()
  for (const d of deals) {
    const userId = text(d?.user_id)
    const cd = d?.crew_details || {}
    const crewName = text(cd.crew_name) || text(cd.full_legal_name)
    const pk = userId || (d?._id ? `ext:${d._id}` : '')
    if (!pk) continue
    const startMs = toMs(d?.deal?.start_date)
    const endMs = toMs(d?.deal?.end_date)
    const lpdMs = toMs(d?.last_pay_day)
    let start = startMs === null ? null : key(startMs)
    let end = endMs === null ? null : key(endMs)
    if (start !== null && lpdMs !== null) {
      const lpd = key(lpdMs)
      if (lpd >= start && (end === null || lpd < end)) end = lpd
    }
    if (start !== null && end !== null && end < start) {
      start = null
      end = null
    }
    if (!people.has(pk)) {
      const listed = Boolean(userId) && nameOfUser.has(userId)
      people.set(pk, {
        key: pk,
        userId,
        name: listed ? nameOfUser.get(userId) : crewName || text(d?.deal_reference),
        inCrewList: listed,
        deals: [],
      })
    }
    people.get(pk).deals.push({
      status: text(d?.status),
      booked: BOOKED.has(text(d?.status)),
      start,
      end,
      endDate: endMs === null ? null : key(endMs),
      lastPayDay: lpdMs === null ? null : key(lpdMs),
      ref: text(d?.deal_reference),
    })
  }
  return { calendar, crew, people: [...people.values()] }
}
