// The dashboard's server, a Cloudflare Worker with one D1 database bound as DB.
// It is the only place that holds the GitHub token. People sign in with a user name and password, and
// every request is checked here against what the owner allows them, so the page cannot be tricked into more.
const OWNER = 'Dali-jobrane';
const REPO = 'electro-sat-launcher';
const PAGE = 'https://dali-jobrane.github.io';
const FILES = {ads: 'announcements.json', apps: 'catalog.json'};
const RIGHTS = ['ads', 'apps', 'versions'];
const SESSION_HOURS = 12;
const MAX_USERS = 50;
const MAX_UPLOAD = 41 * 1024 * 1024;   // 30 MB as base64
const WINDOW = 15 * 60 * 1000;
const COLORS = ['gold', 'red', 'green', 'blue'];

class Refusal extends Error { constructor(status, code) { super(code); this.status = status; this.code = code; } }
const refuse = (status, code) => { throw new Refusal(status, code); };
const encoder = new TextEncoder();
const hex = bytes => [...new Uint8Array(bytes)].map(b => b.toString(16).padStart(2, '0')).join('');
const random = () => hex(crypto.getRandomValues(new Uint8Array(32)));
const sha256 = async text => hex(await crypto.subtle.digest('SHA-256', encoder.encode(text)));
const toBase64 = text => { let s = ''; for (const b of encoder.encode(text)) s += String.fromCharCode(b); return btoa(s); };
const fromBase64 = text => new TextDecoder().decode(Uint8Array.from(atob(text.replace(/\s/g, '')), c => c.charCodeAt(0)));

const TABLES = [
  'CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, name TEXT NOT NULL, owner INTEGER NOT NULL DEFAULT 0, enabled INTEGER NOT NULL DEFAULT 1, rights TEXT NOT NULL DEFAULT \'\', salt TEXT NOT NULL, hash TEXT NOT NULL, created INTEGER NOT NULL, seen INTEGER)',
  'CREATE TABLE IF NOT EXISTS sessions (id TEXT PRIMARY KEY, user TEXT NOT NULL, expires INTEGER NOT NULL)',
  'CREATE TABLE IF NOT EXISTS attempts (key TEXT NOT NULL, time INTEGER NOT NULL)',
  'CREATE INDEX IF NOT EXISTS attempts_key ON attempts (key, time)',
  'CREATE TABLE IF NOT EXISTS log (time INTEGER NOT NULL, user TEXT NOT NULL, action TEXT NOT NULL, detail TEXT NOT NULL, ref TEXT)',
  'CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)'
];
let ready = null;
const prepare = db => ready ||= db.batch(TABLES.map(sql => db.prepare(sql))).catch(error => { ready = null; throw error; });

/* ---------- people ---------- */
const userId = name => name.normalize('NFKC').trim().toLowerCase();
function checkName(name) {
  if (typeof name !== 'string') refuse(400, 'name');
  const length = [...name.trim()].length;
  if (length < 3 || length > 40 || /[\u0000-\u001f\u007f\u200b-\u200f\u202a-\u202e\u2066-\u2069]/.test(name)) refuse(400, 'name');
  return name.trim().replace(/\s+/g, ' ');
}
// The browser sends a slow PBKDF2 hash of the password, never the password. It is hashed once more here,
// so a copy of the database cannot be used to sign in.
function checkKey(key) { if (typeof key !== 'string' || !/^[0-9a-f]{64}$/.test(key)) refuse(400, 'key'); return key; }
const seal = (salt, key) => sha256(salt + ':' + key);
const readRights = list => Array.isArray(list) ? RIGHTS.filter(right => list.includes(right)) : refuse(400, 'rights');
const publicUser = row => ({name: row.name, owner: !!row.owner, enabled: !!row.enabled, rights: row.owner ? RIGHTS : row.rights.split(',').filter(Boolean), created: row.created, seen: row.seen});
function same(a, b) {
  let difference = a.length ^ b.length;
  for (let i = 0; i < a.length; i++) difference |= a.charCodeAt(i) ^ b.charCodeAt(i % (b.length || 1));
  return !difference;
}
async function limit(db, keys) {
  const now = Date.now();
  for (const [key, most] of keys) {
    const row = await db.prepare('SELECT COUNT(*) AS n FROM attempts WHERE key = ? AND time > ?').bind(key, now - WINDOW).first();
    if (row.n >= most) refuse(429, 'wait');
  }
}
async function failed(db, keys) {
  const now = Date.now();
  await db.batch([...keys.map(([key]) => db.prepare('INSERT INTO attempts (key, time) VALUES (?, ?)').bind(key, now)),
    db.prepare('DELETE FROM attempts WHERE time < ?').bind(now - WINDOW)]);
}
async function openSession(db, row) {
  const secret = random(), now = Date.now();
  await db.batch([
    db.prepare('INSERT INTO sessions (id, user, expires) VALUES (?, ?, ?)').bind(await sha256(secret), row.id, now + SESSION_HOURS * 3600000),
    db.prepare('DELETE FROM sessions WHERE expires < ?').bind(now),
    db.prepare('UPDATE users SET seen = ? WHERE id = ?').bind(now, row.id)
  ]);
  return {session: secret, user: publicUser(row)};
}
async function signedIn(request, db) {
  const secret = (request.headers.get('Authorization') || '').replace(/^Bearer /, '');
  if (!/^[0-9a-f]{64}$/.test(secret)) refuse(401, 'session');
  const id = await sha256(secret);
  const row = await db.prepare('SELECT users.* FROM sessions JOIN users ON users.id = sessions.user WHERE sessions.id = ? AND sessions.expires > ? AND users.enabled = 1')
    .bind(id, Date.now()).first();
  if (!row) refuse(401, 'session');
  return {row, id};
}
const may = (row, right) => { if (!row.owner && !row.rights.split(',').includes(right)) refuse(403, 'right'); };
const ownerOnly = row => { if (!row.owner) refuse(403, 'right'); };
const note = (db, row, action, detail = '', ref = null) =>
  db.prepare('INSERT INTO log (time, user, action, detail, ref) VALUES (?, ?, ?, ?, ?)').bind(Date.now(), row.name, action, detail, ref).run();

/* ---------- GitHub ---------- */
async function github(token, path, options = {}) {
  const response = await fetch('https://api.github.com' + path, {
    ...options, headers: {Accept: 'application/vnd.github+json', Authorization: 'Bearer ' + token, 'User-Agent': 'electro-sat-dashboard', 'X-GitHub-Api-Version': '2022-11-28'}
  });
  if (response.status === 401) refuse(503, 'link');
  if (response.status === 409 || response.status === 422) refuse(409, 'changed');
  if (response.status === 404) refuse(404, 'missing');
  if (!response.ok) refuse(502, 'github');
  return {data: await response.json(), expires: response.headers.get('github-authentication-token-expiration')};
}
async function savedToken(db) {
  const row = await db.prepare('SELECT value FROM settings WHERE key = \'token\'').first();
  return row ? row.value : refuse(503, 'link');
}
const contents = name => `/repos/${OWNER}/${REPO}/contents/${name}`;
const repo = path => `/repos/${OWNER}/${REPO}${path}`;

/* ---------- what may be written: only the shapes the launcher reads ---------- */
const text = (value, most) => typeof value === 'string' && value.length <= most ? value : refuse(400, 'content');
function link(value, optional) {
  text(value, 2000);
  if (optional && !value) return '';
  let url;
  try { url = new URL(value); } catch (_) { refuse(400, 'content'); }
  return url.protocol === 'https:' ? value : refuse(400, 'content');
}
const shapes = {
  ads(data) {
    if (!data || !Array.isArray(data.items) || data.items.length > 10 || !data.style) refuse(400, 'content');
    const items = data.items.map(item => ({
      enabled: !!item.enabled, label: text(item.label, 16), message: text(item.message, 500), color: COLORS.includes(item.color) ? item.color : 'gold'
    }));
    const first = items.find(item => item.enabled && item.message);
    return {
      enabled: !!data.active && !!first, label: first ? first.label : 'OFFERS', message: first ? first.message : '', version: 2, active: !!data.active,
      style: {size: ['small', 'medium', 'large'].includes(data.style.size) ? data.style.size : 'small', speed: ['slow', 'normal', 'fast'].includes(data.style.speed) ? data.style.speed : 'normal'},
      items
    };
  },
  apps(data) {
    if (!data || !Array.isArray(data.apps) || data.apps.length > 100) refuse(400, 'content');
    return {apps: data.apps.map(app => ({
      name: text(app.name, 80) || refuse(400, 'content'), apkUrl: link(app.apkUrl), version: text(app.version, 32), description: text(app.description, 160), iconUrl: link(app.iconUrl, true)
    }))};
  }
};

/* ---------- requests ---------- */
async function body(request, most = 200000) {
  const raw = await request.text();
  if (raw.length > most) refuse(413, 'size');
  let data;
  try { data = JSON.parse(raw); } catch (_) { refuse(400, 'content'); }
  return data && typeof data === 'object' ? data : refuse(400, 'content');
}
async function route(request, env, url) {
  const db = env.DB, method = request.method, [, first = '', second = '', third = ''] = url.pathname.split('/').map(decodeURIComponent);
  const is = (verb, path) => method === verb && first === path;
  const ip = request.headers.get('CF-Connecting-IP') || 'local';

  if (is('GET', 'status')) return {linked: !!await db.prepare('SELECT 1 FROM users WHERE owner = 1').first()};

  // Whoever holds the owner's GitHub token owns the dashboard. This is how it is linked the first time,
  // when the token expires, and when the owner forgets the password.
  if (is('POST', 'link')) {
    const keys = [['link:' + ip, 10]];
    await limit(db, keys);
    const data = await body(request), name = checkName(data.name), key = checkKey(data.key), id = userId(name);
    if (typeof data.token !== 'string' || !/^github_pat_\w{20,300}$/.test(data.token)) refuse(400, 'token');
    try {
      const user = await github(data.token, '/user');
      if (String(user.data.login).toLowerCase() !== OWNER.toLowerCase()) refuse(400, 'token');
      const access = await github(data.token, repo(''));
      if (!access.data.permissions || !access.data.permissions.push) refuse(400, 'token');
    } catch (error) { await failed(db, keys); if (error.code === 'link' || error.code === 'missing') refuse(400, 'token'); throw error; }
    const taken = await db.prepare('SELECT * FROM users WHERE id = ?').bind(id).first();
    if (taken && !taken.owner && !same(await seal(taken.salt, key), taken.hash)) refuse(409, 'taken');
    const salt = random(), hash = await seal(salt, key);
    // Another owner is stopped, not deleted: the new one decides what happens to that account.
    await db.batch([
      db.prepare('DELETE FROM sessions WHERE user IN (SELECT id FROM users WHERE owner = 1) OR user = ?').bind(id),
      db.prepare('UPDATE users SET owner = 0, enabled = 0, rights = \'\' WHERE owner = 1 AND id <> ?').bind(id),
      db.prepare('INSERT INTO users (id, name, owner, enabled, rights, salt, hash, created) VALUES (?, ?, 1, 1, \'\', ?, ?, ?) ON CONFLICT (id) DO UPDATE SET owner = 1, enabled = 1, rights = \'\', salt = excluded.salt, hash = excluded.hash').bind(id, name, salt, hash, Date.now()),
      db.prepare('INSERT INTO settings (key, value) VALUES (\'token\', ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value').bind(data.token)
    ]);
    const row = await db.prepare('SELECT * FROM users WHERE id = ?').bind(id).first();
    await note(db, row, 'link');
    // Before there was a server, the encrypted token was a public file. It is not needed any more.
    try {
      const old = await github(data.token, contents('login.json') + '?ref=main');
      await github(data.token, contents('login.json'), {method: 'DELETE', body: JSON.stringify({message: 'Remove the old dashboard sign-in', branch: 'main', sha: old.data.sha})});
    } catch (error) { if (!(error instanceof Refusal)) throw error; }
    return openSession(db, row);
  }

  if (is('POST', 'login')) {
    const data = await body(request), id = typeof data.name === 'string' ? userId(data.name).slice(0, 80) : '', key = checkKey(data.key);
    const keys = [['pair:' + ip + ':' + id, 6], ['ip:' + ip, 30], ['name:' + id, 60]];
    await limit(db, keys);
    const row = await db.prepare('SELECT * FROM users WHERE id = ?').bind(id).first();
    const hash = await seal(row ? row.salt : '0', key);
    if (!row || !same(hash, row.hash)) { await failed(db, keys); refuse(401, 'password'); }
    if (!row.enabled) refuse(403, 'disabled');
    return openSession(db, row);
  }

  const {row: me, id: session} = await signedIn(request, db);
  if (is('GET', 'me')) return {user: publicUser(me)};
  if (is('POST', 'logout')) { await db.prepare('DELETE FROM sessions WHERE id = ?').bind(session).run(); return {}; }
  if (is('POST', 'password')) {
    const data = await body(request), keys = [['change:' + me.id, 8]];
    await limit(db, keys);
    if (!same(await seal(me.salt, checkKey(data.current)), me.hash)) { await failed(db, keys); refuse(403, 'password'); }
    const salt = random();
    await db.batch([
      db.prepare('UPDATE users SET salt = ?, hash = ? WHERE id = ?').bind(salt, await seal(salt, checkKey(data.key)), me.id),
      db.prepare('DELETE FROM sessions WHERE user = ? AND id <> ?').bind(me.id, session)
    ]);
    await note(db, me, 'password');
    return {};
  }

  // The owner hands the dashboard to another user, and either stays as an ordinary user or leaves.
  if (is('POST', 'transfer')) {
    ownerOnly(me);
    const data = await body(request), keys = [['change:' + me.id, 8]];
    await limit(db, keys);
    if (!same(await seal(me.salt, checkKey(data.current)), me.hash)) { await failed(db, keys); refuse(403, 'password'); }
    const next = await db.prepare('SELECT * FROM users WHERE id = ? AND owner = 0 AND enabled = 1').bind(userId(checkName(data.name))).first();
    if (!next) refuse(404, 'missing');
    // One batch is one transaction, so there is never a moment with two owners or none.
    await db.batch([
      data.leave ? db.prepare('DELETE FROM users WHERE id = ?').bind(me.id) : db.prepare('UPDATE users SET owner = 0, rights = ? WHERE id = ?').bind(RIGHTS.join(','), me.id),
      db.prepare('UPDATE users SET owner = 1, rights = \'\' WHERE id = ?').bind(next.id),
      db.prepare('DELETE FROM sessions WHERE user = ?' + (data.leave ? ' OR user = ?' : ' OR (user = ? AND id <> ?)')).bind(...(data.leave ? [next.id, me.id] : [next.id, me.id, session]))
    ]);
    await note(db, me, data.leave ? 'transfer-leave' : 'transfer', next.name);
    return {};
  }

  /* the owner's page */
  if (first === 'users') {
    ownerOnly(me);
    if (method === 'GET') {
      const users = await db.prepare('SELECT * FROM users ORDER BY owner DESC, created').all();
      const log = await db.prepare('SELECT time, user, action, detail FROM log ORDER BY time DESC, rowid DESC LIMIT 40').all();
      let expires = null;
      try { expires = (await github(await savedToken(db), '/user')).expires; } catch (error) { if (error.code !== 'github') throw error; }
      return {users: users.results.map(publicUser), log: log.results, expires};
    }
    const data = method === 'DELETE' ? {} : await body(request);
    if (method === 'POST') {
      const name = checkName(data.name), id = userId(name), rights = readRights(data.rights), salt = random();
      if ((await db.prepare('SELECT COUNT(*) AS n FROM users').first()).n >= MAX_USERS) refuse(409, 'full');
      if (await db.prepare('SELECT 1 FROM users WHERE id = ?').bind(id).first()) refuse(409, 'taken');
      await db.prepare('INSERT INTO users (id, name, owner, enabled, rights, salt, hash, created) VALUES (?, ?, 0, 1, ?, ?, ?, ?)')
        .bind(id, name, rights.join(','), salt, await seal(salt, checkKey(data.key)), Date.now()).run();
      await note(db, me, 'user-add', name);
      return {};
    }
    const target = await db.prepare('SELECT * FROM users WHERE id = ?').bind(userId(second)).first();
    if (!target) refuse(404, 'missing');
    if (target.owner) refuse(400, 'owner');
    if (method === 'PUT') {
      const changes = [db.prepare('UPDATE users SET rights = ?, enabled = ? WHERE id = ?').bind(readRights(data.rights).join(','), data.enabled ? 1 : 0, target.id)];
      if (data.key) {
        const salt = random();
        changes.push(db.prepare('UPDATE users SET salt = ?, hash = ? WHERE id = ?').bind(salt, await seal(salt, checkKey(data.key)), target.id));
      }
      if (data.key || !data.enabled) changes.push(db.prepare('DELETE FROM sessions WHERE user = ?').bind(target.id));
      await db.batch(changes);
      await note(db, me, data.key ? 'user-password' : 'user-edit', target.name);
      return {};
    }
    if (method === 'DELETE') {
      await db.batch([db.prepare('DELETE FROM sessions WHERE user = ?').bind(target.id), db.prepare('DELETE FROM users WHERE id = ?').bind(target.id)]);
      await note(db, me, 'user-delete', target.name);
      return {};
    }
  }

  /* the launcher's content */
  const file = Object.hasOwn(FILES, second) && FILES[second];
  if (first === 'file' && file) {
    may(me, second);
    const token = await savedToken(db);
    if (method === 'GET') {
      const ref = url.searchParams.get('ref') || 'main';
      if (ref !== 'main' && !/^[0-9a-f]{40}$/.test(ref)) refuse(400, 'content');
      try {
        const {data} = await github(token, contents(file) + '?ref=' + ref);
        return {sha: data.sha, data: JSON.parse(fromBase64(data.content))};
      } catch (error) { if (error.code === 'missing') return {sha: null, data: {}}; throw error; }
    }
    if (method === 'PUT') {
      const sent = await body(request), clean = shapes[second](sent.data);
      const {data} = await github(token, contents(file), {method: 'PUT', body: JSON.stringify({
        message: `Update ${file} from dashboard`, branch: 'main', sha: sent.sha || undefined, content: toBase64(JSON.stringify(clean, null, 2) + '\n')
      })});
      await note(db, me, second, '', data.commit.sha);
      return {sha: data.content.sha};
    }
  }
  if (is('GET', 'history') && file) {
    may(me, second);
    const {data} = await github(await savedToken(db), repo(`/commits?sha=main&per_page=15&path=${file}`));
    const known = await db.prepare('SELECT ref, user FROM log WHERE action = ? AND ref IS NOT NULL ORDER BY time DESC LIMIT 60').bind(second).all();
    const names = Object.fromEntries(known.results.map(entry => [entry.ref, entry.user]));
    return data.map(entry => ({ref: entry.sha, date: entry.commit.author.date, user: names[entry.sha] || ''}));
  }
  if (is('POST', 'upload')) {
    may(me, 'apps');
    const size = Number(request.headers.get('Content-Length')), name = second;
    if (!/^[A-Za-z0-9][A-Za-z0-9._-]{0,90}\.apk$/.test(name)) refuse(400, 'content');
    if (!size || size > MAX_UPLOAD) refuse(413, 'size');
    // The file is passed on as it arrives: it is too large to hold and check here.
    const start = encoder.encode(JSON.stringify({message: `Upload ${name} from dashboard`, branch: 'main'}).slice(0, -1) + ',"content":"'), end = encoder.encode('"}');
    const pipe = new FixedLengthStream(start.length + size + end.length);
    const send = (async () => {
      const writer = pipe.writable.getWriter();
      await writer.write(start);
      writer.releaseLock();
      await request.body.pipeTo(pipe.writable, {preventClose: true});
      const last = pipe.writable.getWriter();
      await last.write(end);
      await last.close();
    })();
    const [{data}] = await Promise.all([github(await savedToken(db), contents('apps/' + name), {method: 'PUT', body: pipe.readable, duplex: 'half'}), send]);
    await note(db, me, 'upload', name);
    return {url: `https://raw.githubusercontent.com/${OWNER}/${REPO}/${data.commit.sha}/apps/${name}`};
  }
  if (first === 'releases') {
    may(me, 'versions');
    const token = await savedToken(db);
    if (method === 'GET') {
      const list = (await github(token, repo('/releases?per_page=20'))).data;
      let official = 0;
      try { official = (await github(token, repo('/releases/latest'))).data.id; } catch (error) { if (error.code !== 'missing') throw error; }
      return list.filter(release => !release.draft).map(release => {
        const apk = release.assets.find(asset => asset.name.endsWith('.apk'));
        return {id: release.id, name: release.tag_name.replace(/^v/, ''), test: release.prerelease, official: release.id === official, date: release.published_at,
          downloads: release.assets.reduce((sum, asset) => sum + asset.download_count, 0), url: apk ? apk.browser_download_url : ''};
      });
    }
    if (method === 'POST' && /^\d+$/.test(second) && third === 'official') {
      const {data} = await github(token, repo('/releases/' + second), {method: 'PATCH', body: JSON.stringify({prerelease: false, make_latest: 'true'})});
      await note(db, me, 'official', data.tag_name.replace(/^v/, ''));
      return {};
    }
  }
  return refuse(404, 'missing');
}

export default {
  async fetch(request, env) {
    const headers = {
      'Access-Control-Allow-Origin': PAGE, 'Vary': 'Origin', 'Cache-Control': 'no-store', 'Content-Type': 'application/json; charset=utf-8',
      'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer'
    };
    const answer = (status, data) => new Response(JSON.stringify(data), {status, headers});
    if (request.method === 'OPTIONS') {
      return new Response(null, {status: 204, headers: {...headers, 'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE', 'Access-Control-Allow-Headers': 'Authorization, Content-Type', 'Access-Control-Max-Age': '86400'}});
    }
    const origin = request.headers.get('Origin');
    if (origin && origin !== PAGE) return answer(403, {error: 'origin'});
    try {
      await prepare(env.DB);
      return answer(200, await route(request, env, new URL(request.url)));
    } catch (error) {
      if (error instanceof Refusal) return answer(error.status, {error: error.code});
      console.error(error);
      return answer(500, {error: 'server'});
    }
  }
};
