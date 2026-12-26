// electro-sat.pages.dev, a Cloudflare Pages project that holds only this script (as _worker.js).
// It serves the public site and always hands out the newest official APK, all under one short address.
const SITE = 'https://dali-jobrane.github.io/electro-sat/site/';
const RELEASE = 'https://github.com/Dali-jobrane/electro-sat-launcher/releases/latest';
const CONTACTS = 'https://raw.githubusercontent.com/Dali-jobrane/electro-sat-launcher/main/contact.json';
const APK = '/Electro-Sat.apk';
const FILES = {
  '/': ['index.html', 'text/html; charset=utf-8', 300], '/style.css': ['style.css', 'text/css; charset=utf-8', 86400], '/page.js': ['page.js', 'text/javascript; charset=utf-8', 86400],
  '/demo.js': ['demo.js', 'text/javascript; charset=utf-8', 86400],
  '/logo.png': ['logo.png', 'image/png', 86400], '/share.png': ['share.png', 'image/png', 86400], '/icon-180.png': ['icon-180.png', 'image/png', 86400], '/icon-192.png': ['icon-192.png', 'image/png', 86400],
  '/readex-regular.woff': ['readex-regular.woff', 'font/woff', 604800], '/readex-bold.woff': ['readex-bold.woff', 'font/woff', 604800], '/ReadexPro-OFL.txt': ['ReadexPro-OFL.txt', 'text/plain; charset=utf-8', 604800]
};
const SAFE = {'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer', 'X-Frame-Options': 'DENY', 'Strict-Transport-Security': 'max-age=31536000'};
const reply = (body, status, headers) => new Response(body, {status, headers: {...SAFE, ...headers}});
const json = (data, seconds) => reply(JSON.stringify(data), 200, {'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'public, max-age=' + seconds});
const get = (url, seconds, options = {}) => fetch(url, {headers: {'User-Agent': 'electro-sat-site'}, cf: {cacheEverything: true, cacheTtlByStatus: {'200-399': seconds, '400-599': 0}}, ...options});

export default {
  async fetch(request) {
    const url = new URL(request.url), path = url.pathname.replace(/(.)\/$/, '$1');
    if (request.method !== 'GET' && request.method !== 'HEAD') return reply('', 405, {Allow: 'GET, HEAD'});
    const bare = request.method === 'HEAD';
    try {
      // The name ends in .apk, which is how TV download apps recognise the file.
      if (path === '/app') return reply(null, 302, {Location: APK, 'Cache-Control': 'no-store'});
      if (path === APK) {
        const file = await get(RELEASE + '/download/Electro-Sat-Launcher.apk', 60);
        if (!file.ok) throw new Error('apk ' + file.status);
        const headers = {'Content-Type': 'application/vnd.android.package-archive', 'Content-Disposition': 'attachment; filename="Electro-Sat.apk"', 'Cache-Control': 'no-cache'};
        if (file.headers.get('Content-Length')) headers['Content-Length'] = file.headers.get('Content-Length');
        return reply(bare ? null : file.body, 200, headers);
      }
      if (path === '/version.json') {
        const page = await get(RELEASE, 60, {redirect: 'manual'}), tag = (page.headers.get('Location') || '').match(/\/tag\/v?([0-9.]+)$/);
        if (!tag) throw new Error('version');
        return json({version: tag[1]}, 60);
      }
      if (path === '/contact.json') {
        const file = await get(CONTACTS, 30);
        if (!file.ok) throw new Error('contact ' + file.status);
        return json({links: (await file.json()).links.filter(link => link.enabled)}, 30);   // hidden ones stay hidden
      }
      const known = Object.hasOwn(FILES, path) && FILES[path];
      if (known) {
        const file = await get(SITE + known[0] + url.search, 60);
        if (!file.ok) throw new Error(known[0] + ' ' + file.status);
        return reply(bare ? null : file.body, 200, {'Content-Type': known[1], 'Cache-Control': 'public, max-age=' + known[2]});
      }
      return reply(null, 302, {Location: '/'});
    } catch (error) {
      console.error(error);
      return reply(bare ? null : 'Electro-Sat: try again in a minute.', 503, {'Content-Type': 'text/plain; charset=utf-8', 'Retry-After': '60', 'Cache-Control': 'no-store'});
    }
  }
};
