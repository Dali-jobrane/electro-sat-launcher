// electro-sat-panel.pages.dev, a Cloudflare Pages project that holds only this script (as _worker.js).
// It serves the dashboard's page from docs/ (GitHub Pages), so that publishing there is enough. No secrets here.
const SOURCE = 'https://dali-jobrane.github.io/electro-sat-launcher/';
const TYPES = {html: 'text/html; charset=utf-8', js: 'text/javascript; charset=utf-8', css: 'text/css; charset=utf-8', png: 'image/png', woff: 'font/woff', webmanifest: 'application/manifest+json'};
const SAFE = {'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer', 'X-Frame-Options': 'DENY', 'Content-Security-Policy': "frame-ancestors 'none'",
  'Strict-Transport-Security': 'max-age=31536000', 'X-Robots-Tag': 'noindex, nofollow'};
const reply = (body, status, headers) => new Response(body, {status, headers: {...SAFE, ...headers}});

export default {
  async fetch(request) {
    if (request.method !== 'GET' && request.method !== 'HEAD') return reply('', 405, {Allow: 'GET, HEAD'});
    const url = new URL(request.url), name = url.pathname === '/' ? 'index.html' : url.pathname.slice(1), kind = (/^[a-z0-9-]+\.([a-z]+)$/.exec(name) || [])[1];
    const type = Object.hasOwn(TYPES, kind) && TYPES[kind];
    if (url.pathname === '/index.html') return reply(null, 302, {Location: '/'});
    if (!type) return reply('Not found', 404, {'Content-Type': 'text/plain'});
    const version = /^\?v=\d+$/.test(url.search) ? url.search : '';
    try {
      const file = await fetch(SOURCE + (name === 'index.html' ? '' : name) + version, {headers: {'User-Agent': 'electro-sat-panel'}, cf: {cacheEverything: true, cacheTtlByStatus: {'200-299': 30, '300-599': 0}}});
      if (file.status === 404) return reply('Not found', 404, {'Content-Type': 'text/plain'});
      if (!file.ok) throw new Error(String(file.status));
      return reply(request.method === 'HEAD' ? null : file.body, 200, {'Content-Type': type, 'Cache-Control': name === 'index.html' ? 'no-cache' : 'public, max-age=600'});
    } catch (_) {
      return reply('The dashboard cannot be reached now. Try again in a minute.', 502, {'Content-Type': 'text/plain', 'Cache-Control': 'no-store'});
    }
  }
};
