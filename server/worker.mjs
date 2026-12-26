import { dashboard } from './dashboard.mjs'

const DAY = 86400
const headers = {
  'Cache-Control': 'private, no-store',
  'X-Content-Type-Options': 'nosniff',
  'Referrer-Policy': 'no-referrer',
  'X-Frame-Options': 'DENY'
}

function reply(status, value) {
  return value === undefined ? new Response(null, {status, headers}) : Response.json(value, {status, headers})
}

async function hash(value) {
  const bytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value))
  return Array.from(new Uint8Array(bytes), b => b.toString(16).padStart(2, '0')).join('')
}

export async function handle(request, env, now) {
  const path = new URL(request.url).pathname
  if (path === '/' && request.method === 'GET') {
    const nonce = crypto.randomUUID()
    return new Response(dashboard(nonce), {headers: {
      ...headers, 'Content-Type': 'text/html;charset=utf-8',
      'Content-Security-Policy': "default-src 'none'; connect-src 'self'; frame-ancestors 'none'; form-action 'none'; base-uri 'none'; style-src 'nonce-" + nonce + "'; script-src 'nonce-" + nonce + "'"
    }})
  }
  if (path !== '/activity' && path !== '/summary') return reply(404)
  if (request.method !== 'POST') return reply(405)
  const address = request.headers.get('cf-connecting-ip') || 'local'
  const key = await hash(path + ':' + Math.floor(now/60) + ':' + address)
  if (!(await env.LIMIT.limit({key})).success) return reply(429)
  if (path === '/summary') {
    const token = request.headers.get('Authorization') || ''
    if (!/^Bearer [a-f0-9]{64}$/.test(token) || await hash(token.slice(7)) !== env.ADMIN_SHA256)
      return reply(401)
    const {results} = await env.DB.prepare(
      'SELECT device, version, COUNT(*) AS month, SUM(seen>?) AS week, SUM(seen>?) AS day, SUM(seen>?) AS live FROM activity WHERE seen>? GROUP BY device,version ORDER BY month DESC'
    ).bind(now-7*DAY, now-DAY, now-900, now-30*DAY).all()
    return reply(200, {now, groups: results})
  }
  if (request.headers.get('Content-Type')?.split(';')[0] !== 'application/json') return reply(415)
  const size = Number(request.headers.get('Content-Length'))
  if (!Number.isInteger(size) || size <= 0 || size > 512) return reply(413)
  const body = await request.json().catch(() => null)
  if (body === null || Object.keys(body).sort().join() !== 'device,id,version' ||
      typeof body.id !== 'string' || !/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(body.id) ||
      !['HP','TV'].includes(body.device) || typeof body.version !== 'string' ||
      !/^\d{1,4}\.\d{1,4}\.\d{1,4}$/.test(body.version)) return reply(400)
  await env.DB.prepare('INSERT INTO activity(installation,device,version,seen) VALUES(?,?,?,?) ON CONFLICT(installation) DO UPDATE SET seen=excluded.seen, device=excluded.device, version=excluded.version WHERE activity.seen<=excluded.seen-60')
    .bind(await hash(body.id), body.device, body.version, now).run()
  return reply(204)
}

export default {
  async fetch(request, env) {
    try { return await handle(request, env, Math.floor(Date.now()/1000)) }
    catch { return reply(503) }
  },
  async scheduled(event, env) {
    await env.DB.prepare('DELETE FROM activity WHERE seen<=?').bind(Math.floor(event.scheduledTime / 1000)-30*DAY).run()
  }
}
